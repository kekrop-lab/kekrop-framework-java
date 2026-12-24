package org.kekrop.web.handler.route;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropClassInterfaceList;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.typearg.KekropTypeArgument;

/**
 * Reads {@code kekrop-web}'s route/parameter annotations off a set of already-read classes, builds the
 * whole application's {@link RouteTable}, and runs every build-time consistency check of it: each
 * violation is a {@link RouteTableException} (an ERROR), and the few non-fatal findings are logged as
 * warnings.
 *
 * <p><b>Not itself an {@code org.kekrop.engine.Handler}.</b> Wiring this builder into a live engine run
 * — a {@code Handler} implementation, its {@code @AutoService} registration, and where the resulting
 * table is consumed to generate code — is the scope ("generate the dispatcher and its
 * {@code ServiceLoader} registration"). This class's deliverable is the read-and-validate step
 * itself: a plain function from the classes a build already produced to a validated {@link RouteTable},
 * independently testable without a live {@code KekropEngine} run (mirrors how {@code kekrop-bytecode}'s own
 * round-trip suites build model fixtures directly via the {@code Kekrop*Builder} family rather than
 * compiling and reading real {@code .class} files — {@code ClassMethodRoundTripTest} is the precedent).
 *
 * <p><b>Class resolution is scoped to the classes handed to {@link #build}.</b> A group interface, a
 * thrown exception class, or an enum type declared OUTSIDE that set (e.g. in a dependency jar this
 * builder was never given) cannot be resolved — this is the same {@code classesDir}-first,
 * classpath-fallback problem {@code Context}/{@code ClassWorld} solve in every other handler, and this
 * class deliberately does not solve it a second time outside the engine (see the class-level note
 * above). An unresolvable class reference therefore either fails the check that needed it (a parameter
 * whose group interface cannot be found) or is treated as contributing nothing further (an unresolvable
 * thrown-exception superclass simply stops the {@code @StatusCode} walk, falling back to the universal
 * {@code 500}) — never a silent guess.
 */
public final class RouteTableBuilder {

    private static final String ROUTE = "org.kekrop.web.Route";
    private static final String BODY = "org.kekrop.web.Body";
    private static final String CLIENT_IP = "org.kekrop.web.ClientIp";
    private static final String PATH_GROUP = "org.kekrop.web.PathGroup";
    private static final String QUERY_GROUP = "org.kekrop.web.QueryGroup";
    private static final String HEADER_GROUP = "org.kekrop.web.HeaderGroup";
    private static final String COOKIE_GROUP = "org.kekrop.web.CookieGroup";
    private static final String QUERY = "org.kekrop.web.Query";
    private static final String HEADER = "org.kekrop.web.Header";
    private static final String COOKIE = "org.kekrop.web.Cookie";
    private static final String STATUS = "org.kekrop.web.Status";
    private static final String STATUS_CODE = "org.kekrop.web.StatusCode";
    private static final String ERROR_CODE = "org.kekrop.web.ErrorCode";
    private static final String MAX_BODY_SIZE = "org.kekrop.web.MaxBodySize";
    private static final String DOC = "org.kekrop.web.Doc";
    private static final String NULLABLE = "org.jetbrains.annotations.Nullable";
    private static final String RESPONSE = "org.kekrop.web.Response";
    private static final String LIST = "java.util.List";
    private static final String VOID_WRAPPER = "java.lang.Void";
    private static final String OBJECT = "java.lang.Object";
    private static final String STRING_TYPE = "java.lang.String";
    private static final String INTERCEPTS = "org.kekrop.web.Intercepts";
    private static final String INTERCEPTOR = "org.kekrop.web.Interceptor";
    private static final String BEFORE_METHOD_NAME = "before";
    static final String IDEMPOTENT = "org.kekrop.web.Idempotent";
    static final String CONDITIONAL_GET = "org.kekrop.web.ConditionalGet";
    private static final String IDEMPOTENCY_SCOPE = "org.kekrop.web.IdempotencyScope";
    private static final String DOWNLOAD_FILE = "org.kekrop.web.DownloadFile";
    private static final String DOWNLOAD_TYPE = "org.kekrop.web.DownloadType";

    /** The one media type of a download route that carries no {@code @DownloadType} (WEB-HANDLER-OPENAPI-26). */
    private static final String DEFAULT_DOWNLOAD_MEDIA_TYPE = "application/octet-stream";

    /** {@code type/subtype}, each name made of the restricted-name characters of RFC 6838 (WEB-HANDLER-OPENAPI-31). */
    private static final java.util.regex.Pattern MEDIA_TYPE =
            java.util.regex.Pattern.compile(
                    "[A-Za-z0-9][A-Za-z0-9!#$&\\-^_.+]*/[A-Za-z0-9][A-Za-z0-9!#$&\\-^_.+]*");

    /** (D6): the qualified name of the ready-made {@code @QueryGroup} shipped in
     * {@code kekrop-web} — referenced by NAME only (WEB-HANDLER-CLASSPATH-2: this module depends on kekrop-web's
     * annotation surface, never a compile dependency on this one specific interface). See {@link
     * #isPageQueryGroup(KekropInterface, Function)}. */
    static final String PAGE_QUERY_QNAME = "org.kekrop.web.PageQuery";

    /**
     * Class-level annotations this builder already recognizes for their own purpose — skipped purely as
     * an optimization when scanning a controller class's own annotations for one carrying
     * {@code @Intercepts}: {@code @Route}/{@code @Doc} never carry it, so resolving them is
     * wasted work, never a correctness requirement — {@link #readInterceptsAnnotation} would answer
     * {@code null} for either regardless. An unrecognized class-level annotation NOT in this set is still
     * resolved the same, permissive, resolver-based way {@link #findInterceptorMarkerAnnotation} already
     * uses for a parameter: carrying no {@code @Intercepts} is simply not an interceptor usage, never a
     * build ERROR, since /the error list names only the parameter placement for
     * that specific check.
     */
    private static final Set<String> CLASS_LEVEL_NON_MARKER = Set.of(ROUTE, DOC);

    /**
     * Method-level annotations this builder already recognizes for their own purpose — the seven verb
     * annotations plus their {@code @Repeatable} containers, {@code @Status} and {@code @Doc} — skipped
     * as the identical optimization {@link #CLASS_LEVEL_NON_MARKER}'s own javadoc describes, never a
     * correctness requirement.
     */
    private static final Set<String> METHOD_LEVEL_NON_MARKER = buildMethodLevelNonMarkerSet();

    @NotNull
    private static Set<String> buildMethodLevelNonMarkerSet() {
        Set<String> names = new HashSet<>();
        names.add(STATUS);
        names.add(DOC);
        names.add(IDEMPOTENT);
        names.add(CONDITIONAL_GET);
        for (HttpVerb verb : HttpVerb.values()) {
            names.add(verb.annotationQName());
            names.add(verb.listAnnotationQName());
        }
        return Set.copyOf(names);
    }

    /** {@code @Query}'s own {@code NO_DEFAULT} sentinel ({@code "\u0000"}) — mirrored here rather than
     * a compile dependency on the annotation constant, since the value is read out of the model, never
     * off the live {@code Query} class. */
    private static final String NO_DEFAULT = "\u0000";

    /**
     * The accepted Java type names for a {@link ParameterSource#PATH}/{@link ParameterSource#QUERY}/
     * {@link ParameterSource#HEADER}/{@link ParameterSource#COOKIE} group member's own return type
     * ("types, derived from the database feature's logical types"),
     * short of an enum, which is checked structurally ({@link #isEnum}) since the set of enum types is
     * open.
     */
    private static final Set<String> ACCEPTED_MEMBER_TYPES =
            Set.of(
                    "int",
                    "long",
                    "boolean",
                    "java.lang.String",
                    "java.lang.Integer",
                    "java.lang.Long",
                    "java.lang.Boolean",
                    "java.math.BigDecimal",
                    "java.time.LocalDate",
                    "java.time.Instant");

    /** {@link org.kekrop.web.ErrorCode#value()}'s own format rule — the same
     * {@code UPPER_SNAKE} pattern {@code KekropViolation#CODE_PATTERN} enforces at construction time, one
     * leading letter then any run of uppercase letters, digits or underscores. Enforced here, at build
     * time, since a declared {@code @ErrorCode} is read structurally, never constructed by application
     * code the way a {@code KekropViolation} is. */
    private static final Pattern ERROR_CODE_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]*");

    /**
     * The RFC 9110 §15 standard reason phrase, in {@code UPPER_SNAKE}, for every status this framework's
     * own failure paths can realistically produce — the status-derived {@code @ErrorCode} fallback's own
     * table ("the RFC 9110 reason phrase in UPPER_SNAKE"). A {@code
     * 5xx} status never consults this table at all ({@link #statusDerivedErrorCode} short-circuits to
     * {@code INTERNAL_ERROR} first), so no {@code 5xx} entry is carried here.
     */
    private static final Map<Integer, String> STATUS_REASON_CODES = buildStatusReasonCodes();

    @NotNull
    private static Map<Integer, String> buildStatusReasonCodes() {
        Map<Integer, String> codes = new HashMap<>();
        codes.put(100, "CONTINUE");
        codes.put(101, "SWITCHING_PROTOCOLS");
        codes.put(200, "OK");
        codes.put(201, "CREATED");
        codes.put(202, "ACCEPTED");
        codes.put(203, "NON_AUTHORITATIVE_INFORMATION");
        codes.put(204, "NO_CONTENT");
        codes.put(205, "RESET_CONTENT");
        codes.put(206, "PARTIAL_CONTENT");
        codes.put(300, "MULTIPLE_CHOICES");
        codes.put(301, "MOVED_PERMANENTLY");
        codes.put(302, "FOUND");
        codes.put(303, "SEE_OTHER");
        codes.put(304, "NOT_MODIFIED");
        codes.put(307, "TEMPORARY_REDIRECT");
        codes.put(308, "PERMANENT_REDIRECT");
        codes.put(400, "BAD_REQUEST");
        codes.put(401, "UNAUTHORIZED");
        codes.put(402, "PAYMENT_REQUIRED");
        codes.put(403, "FORBIDDEN");
        codes.put(404, "NOT_FOUND");
        codes.put(405, "METHOD_NOT_ALLOWED");
        codes.put(406, "NOT_ACCEPTABLE");
        codes.put(407, "PROXY_AUTHENTICATION_REQUIRED");
        codes.put(408, "REQUEST_TIMEOUT");
        codes.put(409, "CONFLICT");
        codes.put(410, "GONE");
        codes.put(411, "LENGTH_REQUIRED");
        codes.put(412, "PRECONDITION_FAILED");
        codes.put(413, "CONTENT_TOO_LARGE");
        codes.put(414, "URI_TOO_LONG");
        codes.put(415, "UNSUPPORTED_MEDIA_TYPE");
        codes.put(416, "RANGE_NOT_SATISFIABLE");
        codes.put(417, "EXPECTATION_FAILED");
        codes.put(421, "MISDIRECTED_REQUEST");
        codes.put(422, "UNPROCESSABLE_CONTENT");
        codes.put(426, "UPGRADE_REQUIRED");
        return Map.copyOf(codes);
    }

    private RouteTableBuilder() {}

    /**
     * Builds and validates the whole route table from {@code classes}, then prints it into {@code log}
     * ("the whole route table is printed into the build log").
     *
     * @param classes every class this build has read, controllers and their group interfaces alike,
     *                never {@code null}
     * @param log     the build-time log to print the table into, never {@code null}
     * @return the validated, printed route table, never {@code null}
     * @throws RouteTableException on the first consistency violation found
     */
    @NotNull
    public static RouteTable build(
            @NotNull Collection<KekropClass<?>> classes, @NotNull EngineLog log) {
        Map<String, KekropClass<?>> byQName = index(classes);
        List<RouteEntry> entries = new ArrayList<>();
        for (KekropClass<?> candidate : classes) {
            if (candidate instanceof KekropPlainClass plain) {
                // Before isController: a class whose only @Idempotent method has no verb is no
                // controller.
                checkIdempotentHasAVerb(plain);
                checkDownloadTypeOnlyOnRoutes(plain);
            }
            if (candidate instanceof KekropPlainClass controller && isController(controller)) {
                entries.addAll(buildEntriesForController(controller, byQName, log));
            }
        }
        checkDuplicates(entries);
        RouteTable table = new RouteTable(entries);
        table.logTo(log);
        return table;
    }

    @NotNull
    private static Map<String, KekropClass<?>> index(@NotNull Collection<KekropClass<?>> classes) {
        Map<String, KekropClass<?>> byQName = new HashMap<>();
        for (KekropClass<?> clazz : classes) {
            byQName.put(clazz.getQName(), clazz);
        }
        return byQName;
    }

    /**
     * A class is a controller iff at least one of its declared methods carries at least one of the
     * seven verb annotations ({@code WEB-ROUTE-1} — the verb annotations, never the
     * optional class-level {@code @Route}, are the reliably-present trigger).
     */
    private static boolean isController(@NotNull KekropPlainClass candidate) {
        for (KekropPlainMethod method : candidate.getDeclaredMethods()) {
            for (HttpVerb verb : HttpVerb.values()) {
                if (!verbOccurrences(method, verb).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    @NotNull
    private static List<RouteEntry> buildEntriesForController(
            @NotNull KekropPlainClass controller,
            @NotNull Map<String, KekropClass<?>> byQName,
            @NotNull EngineLog log) {
        checkControllerFields(controller, log);
        String routePrefix = readRoutePrefix(controller);
        List<RouteEntry> entries = new ArrayList<>();
        for (KekropPlainMethod method : controller.getDeclaredMethods()) {
            for (HttpVerb verb : HttpVerb.values()) {
                List<String> rawPaths = verbOccurrences(method, verb);
                if (!rawPaths.isEmpty()) {
                    checkHandlerMethodIsStatic(controller, method);
                    checkConditionalGet(controller, method, verb);
                }
                for (String rawPath : rawPaths) {
                    String path = joinPath(routePrefix, rawPath);
                    logWarningIfRootLevelTemplate(controller, method, verb, routePrefix, path, log);
                    List<RouteParameter> parameters =
                            buildParameters(controller, method, byQName::get);
                    checkUnions(method, byQName::get);
                    checkPatchFields(controller, method, byQName::get);
                    checkBodyOnBodylessVerb(controller, method, verb, parameters);
                    checkPathTemplateMatch(controller, method, path, parameters);
                    // Validation-only here: a produced-type mismatch was already caught while
                    // building `parameters` above; this call's own job at whole-application build
                    // time is
                    // the class/method-level marker resolution plus the ordering-cycle check,
                    // neither of
                    // which buildParameters itself performs. DispatcherGenerator calls this
                    // same method again, for the same route, to get the live, generation-ready
                    // ordering.
                    List<InterceptorApplication> interceptors =
                            resolveInterceptors(
                                    routeSite(controller, method),
                                    controller,
                                    method,
                                    parameters,
                                    byQName::get);
                    checkInterceptorBodies(controller, method, interceptors, byQName::get);
                    // Validation-only here too: DispatcherGenerator resolves the
                    // same value again, for the same route, to fold it into the generated
                    // registration.
                    Long maxBodySizeBytes =
                            resolveMaxBodySizeBytes(controller, method, parameters, byQName::get);
                    ReturnInfo returnInfo = resolveReturnInfo(controller, method);
                    // Validation-only here: OpenApiFragmentGenerator reads the same list again.
                    downloadMediaTypes(controller, method, returnInfo);
                    int successCode = resolveSuccessCode(method, returnInfo);
                    IdempotentRoute idempotent =
                            resolveIdempotent(
                                    controller,
                                    method,
                                    verb,
                                    parameters,
                                    interceptors,
                                    returnInfo,
                                    byQName::get);
                    SortedSet<Integer> failureCodes =
                            resolveFailureCodes(
                                    method,
                                    interceptors,
                                    byQName::get,
                                    parameters,
                                    returnInfo.nullable(),
                                    idempotent);
                    // The status of each refusal of a route returning Outcome joins the set
                    // (WEB-HANDLER-FAILURECODES-11).
                    failureCodes.addAll(
                            OutcomeSupport.statusesOf(
                                    OutcomeSupport.refusalsOf(
                                            controller,
                                            method,
                                            parameters,
                                            interceptors,
                                            idempotent,
                                            failureCodes,
                                            byQName::get)));
                    entries.add(
                            new RouteEntry(
                                    verb,
                                    path,
                                    controller.getQName(),
                                    method.getName(),
                                    parameters,
                                    returnInfo.typeName(),
                                    successCode,
                                    failureCodes,
                                    maxBodySizeBytes));
                    logWarningIfBodyOnGetOrHead(controller, method, verb, parameters, log);
                }
            }
        }
        return entries;
    }

    /**
     * Refuses a malformed {@code @Variants} union anywhere the route's body or return type reaches
     * (WEB-HANDLER-VARIANTS-1..5), so a bad union fails the route table build, not only the later generation.
     */
    private static void checkUnions(
            @NotNull KekropPlainMethod method, @NotNull Function<String, KekropClass<?>> resolver) {
        for (KekropMethodParameter parameter : method.getParameterList()) {
            if (hasAnnotationNamed(parameter.getAnnotationMap(), BODY)) {
                UnionSupport.checkReachable(parameter.getType(), resolver);
            }
        }
        UnionSupport.checkReachable(method.getReturnType().getType(), resolver);
    }

    /**
     * Refuses a misplaced {@code PatchField} in this route (WEB-HANDLER-PATCHFIELD-1, -2, -3): the JSON {@code @Body}
     * may hold it as a record component, the return type may not. The other places a route can carry one (a
     * parameter, a parameter group member) are refused where those are bound, and the {@code @Body} of an
     * interceptor by {@link #checkInterceptorBodies}.
     *
     * @param controller the controller class, never {@code null}
     * @param method     the route method, never {@code null}
     * @param resolver   resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when the body or the return type holds a {@code PatchField} where it is not allowed
     */
    private static void checkPatchFields(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull Function<String, KekropClass<?>> resolver) {
        String site = routeSite(controller, method);
        for (KekropMethodParameter parameter : method.getParameterList()) {
            if (hasAnnotationNamed(parameter.getAnnotationMap(), BODY)) {
                checkBodyParameter(
                        site,
                        "the %s@Body parameter '" + parameter.getName() + "'",
                        parameter.getType(),
                        resolver);
            }
        }
        PatchFieldRules.checkAbsent(
                site, "the return type", method.getReturnType().getType(), resolver);
    }

    /**
     * A JSON body may hold a {@code PatchField} component; a multipart body, a record included, may not, because
     * the multipart binder has no part to bind it from (WEB-HANDLER-PATCHFIELD-2).
     *
     * @param site     the route text the message is reported under, never {@code null}
     * @param root     a {@link String#formatted} template with one {@code %s} that is filled with
     *                 {@code "multipart "} or {@code ""}, naming the parameter in the message, never {@code null}
     * @param type     the declared type of the {@code @Body} parameter, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when the body holds a {@code PatchField} where it is not allowed
     */
    private static void checkBodyParameter(
            @NotNull String site,
            @NotNull String root,
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver) {
        if (OpenApiFragmentGenerator.isMultipart(type.getName(), resolver)) {
            PatchFieldRules.checkAbsent(site, root.formatted("multipart "), type, resolver);
        } else {
            PatchFieldRules.checkBody(site, root.formatted(""), type, resolver);
        }
    }

    /** The same body rule for the {@code @Body} parameter of each interceptor of the route. */
    private static void checkInterceptorBodies(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull List<InterceptorApplication> interceptors,
            @NotNull Function<String, KekropClass<?>> resolver) {
        for (InterceptorApplication application : interceptors) {
            for (KekropMethodParameter parameter : application.beforeMethod().getParameterList()) {
                if (hasAnnotationNamed(parameter.getAnnotationMap(), BODY)) {
                    checkBodyParameter(
                            routeSite(controller, method),
                            "the %s@Body parameter '"
                                    + parameter.getName()
                                    + "' of interceptor "
                                    + application.interceptorClass().getQName(),
                            parameter.getType(),
                            resolver);
                }
            }
        }
    }

    // === @ConditionalGet (WEB-HANDLER-ROUTETABLE-18)
    // ==================================================

    /**
     * Whether {@code method} carries {@code @ConditionalGet}. Package-private: the dispatcher and the OpenAPI
     * generator read the same marker.
     *
     * @param method the route method, never {@code null}
     * @return {@code true} when the annotation is present, whether or not the route is a legal place for it
     *         ({@link #checkConditionalGet} decides that)
     */
    static boolean isConditionalGet(@NotNull KekropPlainMethod method) {
        return hasAnnotationNamed(method.getAnnotationMap(), CONDITIONAL_GET);
    }

    /**
     * Build ERROR for {@code @ConditionalGet} on a route occurrence that is not a {@code @Get} or
     * {@code @Head}, or whose declared return type is neither {@code Response<T>} nor {@code Outcome<T, R>}
     * with a body type: a 304 is only ever answered to a read, only a {@code Response}, given directly or
     * carried by an {@code Outcome}, can carry the not-modified outcome, and an {@code Outcome<Void, R>} has no
     * representation to compare (WEB-HANDLER-ROUTETABLE-18).
     * Package-private: {@code DispatcherGenerator} runs the same check, never a second copy. A method without
     * the annotation passes.
     *
     * @param controller the controller class, for the error site, never {@code null}
     * @param method     the route method, never {@code null}
     * @param verb       the verb of the route occurrence being built, never {@code null}; a method that is a
     *                   route for several verbs is checked once per occurrence
     * @throws RouteTableException if the annotation is present and {@code verb} is neither {@code GET} nor
     *                             {@code HEAD}, or the declared return type is neither {@code Response} nor
     *                             {@code Outcome}, or it is {@code Outcome<Void, R>}
     */
    static void checkConditionalGet(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull HttpVerb verb) {
        if (!isConditionalGet(method)) {
            return;
        }
        if (verb != HttpVerb.GET && verb != HttpVerb.HEAD) {
            throw new RouteTableException(
                    routeSite(controller, method)
                            + ": @ConditionalGet is allowed only on a"
                            + " @Get or @Head route, but this method is also a @"
                            + verb.name().charAt(0)
                            + verb.name().substring(1).toLowerCase(java.util.Locale.ROOT)
                            + " route");
        }
        KekropType declared = method.getReturnType().getType();
        // An Outcome<T, R> carries a Response<T> on success, so the not-modified outcome is
        // reachable through it
        // (WEB-HANDLER-ROUTETABLE-18, WEB-HANDLER-OUTCOME-3).
        if (!(declared instanceof KekropComplexType complex)
                || !RESPONSE.equals(complex.getName())
                        && !OutcomeSupport.OUTCOME_QNAME.equals(complex.getName())) {
            throw new RouteTableException(
                    routeSite(controller, method)
                            + ": @ConditionalGet requires the declared"
                            + " return type to be Response<T> or Outcome<T, R> (the not-modified outcome is a Response),"
                            + " but it is '"
                            + declared.getName()
                            + "'");
        }
        if (OutcomeSupport.OUTCOME_QNAME.equals(complex.getName())
                && !complex.getArgumentList().isEmpty()
                && VOID_WRAPPER.equals(complex.getArgumentList().getFirst().getType().getName())) {
            throw new RouteTableException(
                    routeSite(controller, method)
                            + ": @ConditionalGet is not allowed on a route returning Outcome<Void, R>: a success"
                            + " without a body has no representation to compare");
        }
    }

    // === controller-level checks
    // =====================================================================

    /**
     * Build ERROR for a non-static route handler method (WEB-HANDLER-ROUTETABLE-5). Package-private:
     * {@code DispatcherGenerator} runs the same check, never a second copy.
     */
    static void checkHandlerMethodIsStatic(
            @NotNull KekropPlainClass controller, @NotNull KekropPlainMethod method) {
        if (!method.isStatic()) {
            throw new RouteTableException(
                    "route "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "(): a route handler method must be static (a controller"
                            + " is a routing table, not an object — it is never instantiated, so a non-static handler"
                            + " method has no receiver codegen could possibly supply)");
        }
    }

    /**
     * Build ERROR for a mutable static field and WARNING for an instance field of a controller
     * (WEB-HANDLER-ROUTETABLE-6, WEB-HANDLER-ROUTETABLE-7). Package-private: reused by
     * {@code DispatcherGenerator}, not re-derived.
     */
    static void checkControllerFields(
            @NotNull KekropPlainClass controller, @NotNull EngineLog log) {
        for (KekropClassField field : controller.getFieldMap().values()) {
            if (field.isStatic()) {
                if (!field.getModifierList().contains(KekropModifier.FINAL)) {
                    throw new RouteTableException(
                            "controller "
                                    + controller.getQName()
                                    + " declares a mutable (non-final) static field '"
                                    + field.getName()
                                    + "' —"
                                    + " a static field in a server is shared across every request thread; make it"
                                    + " 'static final' or drop it");
                }
            } else {
                log.warn(
                        "controller "
                                + controller.getQName()
                                + " declares instance field '"
                                + field.getName()
                                + "', which is unreachable from any static route handler method and is therefore"
                                + " dead weight (a controller is a routing table, not"
                                + " an object)");
            }
        }
    }

    /** Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived. */
    @NotNull
    static String readRoutePrefix(@NotNull KekropPlainClass controller) {
        KekropAnnotation route = findAnnotation(controller.getAnnotationMap(), ROUTE);
        return route == null ? "" : readStringParam(route, "value", "");
    }

    // === verb + path extraction (handles both the plain and the @Repeatable List form)
    // ===============

    /** Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived. */
    @NotNull
    static List<String> verbOccurrences(@NotNull KekropPlainMethod method, @NotNull HttpVerb verb) {
        List<String> paths = new ArrayList<>();
        KekropAnnotation plain = findAnnotation(method.getAnnotationMap(), verb.annotationQName());
        if (plain != null) {
            paths.add(readStringParam(plain, "value", ""));
        }
        KekropAnnotation container =
                findAnnotation(method.getAnnotationMap(), verb.listAnnotationQName());
        if (container != null) {
            KekropAnnotationParameter values = container.getValues().get("value");
            if (values != null) {
                for (Object nested : values.getValues()) {
                    if (nested instanceof KekropAnnotation one) {
                        paths.add(readStringParam(one, "value", ""));
                    }
                }
            }
        }
        return paths;
    }

    /** Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived. */
    @NotNull
    static String joinPath(@NotNull String prefix, @NotNull String methodPath) {
        String p = stripSlashes(prefix);
        String m = stripSlashes(methodPath);
        StringBuilder joined = new StringBuilder();
        if (!p.isEmpty()) {
            joined.append('/').append(p);
        }
        if (!m.isEmpty()) {
            joined.append('/').append(m);
        }
        return joined.isEmpty() ? "/" : joined.toString();
    }

    @NotNull
    private static String stripSlashes(@NotNull String segment) {
        String trimmed = segment.strip();
        int start = 0;
        int end = trimmed.length();
        while (start < end && trimmed.charAt(start) == '/') {
            start++;
        }
        while (end > start && trimmed.charAt(end - 1) == '/') {
            end--;
        }
        return trimmed.substring(start, end);
    }

    // === parameters
    // ===================================================================================

    /**
     * Every throwable type the route can answer by declaration, deduplicated by qualified name, in one
     * deterministic order (WEB-HANDLER-FAILURECODES-6): the route method's own {@code throws} types in
     * declaration order, then each interceptor's {@code before(...)} {@code throws} types, interceptors in
     * the order given (their run order), each in declaration order.
     *
     * <p>Why one shared list: the failure-code set, the OpenAPI operation and the dispatcher's catch
     * clauses all read it, so the three cannot disagree about which types a route answers. A type
     * thrown without being declared is not in it. Package-private ({@code OpenApiFragmentGenerator},
     * {@code DispatcherGenerator}).
     *
     * @param method       the route method, never {@code null}
     * @param interceptors the route's applied interceptors in run order ({@link #resolveInterceptors}),
     *                     never {@code null}; empty for a route with none
     * @return a new mutable list of qualified names, never {@code null}, without duplicates; empty when
     *         neither the method nor any interceptor declares a {@code throws} type
     */
    @NotNull
    static List<String> declaredThrowableQNames(
            @NotNull KekropPlainMethod method, @NotNull List<InterceptorApplication> interceptors) {
        Set<String> qNames = new LinkedHashSet<>();
        for (KekropThrowable throwable : method.getThrowableList()) {
            qNames.add(throwable.getType().getName());
        }
        for (InterceptorApplication application : interceptors) {
            for (KekropThrowable throwable : application.beforeMethod().getThrowableList()) {
                qNames.add(throwable.getType().getName());
            }
        }
        return new ArrayList<>(qNames);
    }

    /**
     * Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived. Takes a
     * {@code resolver} rather than a preloaded {@code Map} so a caller with no full class collection to
     * index up front (a live, per-class {@code Handler} dispatch — {@code Context::neighbor}) can reuse
     * this exact binding logic; {@link #build} itself passes {@code byQName::get}.
     */
    @NotNull
    static List<RouteParameter> buildParameters(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull Function<String, KekropClass<?>> resolver) {
        List<RouteParameter> parameters = new ArrayList<>();
        String firstBodyParamName = null;
        for (KekropMethodParameter parameter : method.getParameterList()) {
            ReadOnlyKekropAnnotationMap annotations = parameter.getAnnotationMap();
            boolean hasBody = hasAnnotationNamed(annotations, BODY);
            boolean hasClientIp = hasAnnotationNamed(annotations, CLIENT_IP);
            if (hasBody) {
                boolean nullable = hasAnnotationNamed(parameter.getAnnotationMap(), NULLABLE);
                if (firstBodyParamName != null) {
                    throw new RouteTableException(
                            "route "
                                    + controller.getQName()
                                    + "#"
                                    + method.getName()
                                    + "(): two @Body parameters are not allowed ('"
                                    + firstBodyParamName
                                    + "' is the first, '"
                                    + parameter.getName()
                                    + "' is the second)");
                }
                firstBodyParamName = parameter.getName();
                parameters.add(
                        new RouteParameter(
                                ParameterSource.BODY,
                                parameter.getName(),
                                parameter.getType().getName(),
                                nullable,
                                false,
                                null,
                                null,
                                null,
                                null));
            } else if (hasClientIp) {
                String typeName = parameter.getType().getName();
                if (!"java.lang.String".equals(typeName)) {
                    throw new RouteTableException(
                            "route "
                                    + controller.getQName()
                                    + "#"
                                    + method.getName()
                                    + "(): @ClientIp parameter '"
                                    + parameter.getName()
                                    + "' has type '"
                                    + typeName
                                    + "', but @ClientIp only binds a java.lang.String");
                }
                parameters.add(
                        new RouteParameter(
                                ParameterSource.CLIENT_IP,
                                parameter.getName(),
                                typeName,
                                false,
                                false,
                                null,
                                null,
                                null,
                                null));
            } else {
                KekropAnnotation marker = findInterceptorMarkerAnnotation(annotations, resolver);
                if (marker != null) {
                    parameters.add(
                            bindInterceptorParameter(
                                    controller, method, parameter, marker, resolver));
                } else {
                    parameters.addAll(
                            resolveGroupParameter(controller, method, parameter, resolver));
                }
            }
        }
        return parameters;
    }

    @NotNull
    private static List<RouteParameter> resolveGroupParameter(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull KekropMethodParameter parameter,
            @NotNull Function<String, KekropClass<?>> resolver) {
        PatchFieldRules.checkAbsent(
                routeSite(controller, method),
                "the parameter '" + parameter.getName() + "'",
                parameter.getType(),
                resolver);
        String typeQName = parameter.getType().getName();
        KekropClass<?> resolved = resolver.apply(typeQName);
        if (!(resolved instanceof KekropInterface iface)) {
            throw new RouteTableException(
                    "route "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "(): the source of parameter '"
                            + parameter.getName()
                            + "' (type '"
                            + typeQName
                            + "') cannot be determined — it carries no @Body/@ClientIp, its own type is not a"
                            + " resolvable @PathGroup/@QueryGroup/@HeaderGroup/@CookieGroup interface, and none of"
                            + " its own annotations resolves to an interceptor marker (if this parameter"
                            + " is meant to bind an interceptor's produced value, declare @Intercepts(<Interceptor>"
                            + ".class) on its own marker annotation's declaration)");
        }
        ParameterSource source = groupSource(iface);
        if (source == null) {
            throw new RouteTableException(
                    "route "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "(): the source of parameter '"
                            + parameter.getName()
                            + "' (type '"
                            + typeQName
                            + "') cannot be determined — "
                            + typeQName
                            + " carries none (or more than one) of"
                            + " @PathGroup/@QueryGroup/@HeaderGroup/@CookieGroup");
        }
        Map<String, Owned> members = new LinkedHashMap<>();
        gatherGroupMembers(iface, source, resolver, members, new HashSet<>());
        List<RouteParameter> result = new ArrayList<>();
        for (Owned owned : members.values()) {
            PatchFieldRules.checkAbsent(
                    routeSite(controller, method),
                    "the member '"
                            + owned.method().getName()
                            + "' of parameter group "
                            + owned.owner(),
                    owned.method().getReturnType().getType(),
                    resolver);
            result.add(
                    bindMember(
                            controller, method, owned.method(), owned.owner(), source, resolver));
        }
        return result;
    }

    @Nullable
    static ParameterSource groupSource(@NotNull KekropInterface iface) {
        ReadOnlyKekropAnnotationMap map = iface.getAnnotationMap();
        boolean path = hasAnnotationNamed(map, PATH_GROUP);
        boolean query = hasAnnotationNamed(map, QUERY_GROUP);
        boolean header = hasAnnotationNamed(map, HEADER_GROUP);
        boolean cookie = hasAnnotationNamed(map, COOKIE_GROUP);
        int markerCount = (path ? 1 : 0) + (query ? 1 : 0) + (header ? 1 : 0) + (cookie ? 1 : 0);
        if (markerCount != 1) {
            return null;
        }
        if (path) {
            return ParameterSource.PATH;
        }
        if (query) {
            return ParameterSource.QUERY;
        }
        return header ? ParameterSource.HEADER : ParameterSource.COOKIE;
    }

    /**
     * A group interface method paired with the qualified name of the interface it is declared on.
     * Package-private (not {@code private}) so {@link GroupImplementationGenerator} can
     * reuse the exact same extends/conflict-resolved member set this build-time check already
     * computes — the "path-normalization rules live in exactly one place" precedent applied to group
     * composition instead: re-deriving it a second time in the generator would risk the two silently
     * drifting apart.
     */
    record Owned(@NotNull KekropPlainMethod method, @NotNull String owner) {}

    /**
     * Recursively gathers {@code iface}'s own group members plus every one inherited through its
     * {@code extends} chain, into {@code into} (method name &rarr; the member paired with its owning
     * interface). Build ERRORS enforced here: "a group interface extending a group of a DIFFERENT
     * source" and "a name conflict between a group's parents".
     * <p>
     * Package-private ({@link GroupImplementationGenerator}) — see {@link Owned}'s own
     * javadoc for why this is reused rather than re-implemented. Takes a {@code resolver} rather than a
     * preloaded {@code Map} so {@link #buildParameters} — which resolves classes on demand
     * through a live {@code Handler} dispatch's own {@code Context::neighbor}, never a preloaded
     * collection — can pass one straight through to this same extends-chain walk, never a second copy;
     * {@link GroupImplementationGenerator} itself is unaffected and keeps passing {@code byQName::get}.
     *
     * @param visited the qualified names already walked this call, guarding against a cyclical
     *                {@code extends} chain (never legal Java, but never assumed away either)
     */
    static void gatherGroupMembers(
            @NotNull KekropInterface iface,
            @NotNull ParameterSource source,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Owned> into,
            @NotNull Set<String> visited) {
        if (!visited.add(iface.getQName())) {
            return;
        }
        ReadOnlyKekropClassInterfaceList parents = iface.getInterfaceList();
        for (KekropComplexType parentType : parents) {
            String parentQName = parentType.getName();
            KekropClass<?> parentClass = resolver.apply(parentQName);
            if (!(parentClass instanceof KekropInterface parentIface)) {
                throw new RouteTableException(
                        "group interface "
                                + iface.getQName()
                                + " extends "
                                + parentQName
                                + ", which cannot be resolved as a group interface");
            }
            ParameterSource parentSource = groupSource(parentIface);
            if (parentSource != source) {
                throw new RouteTableException(
                        "group interface "
                                + iface.getQName()
                                + " (a "
                                + source
                                + " group) extends "
                                + parentQName
                                + ", which is a "
                                + describeSource(parentSource)
                                + " group — a group may only extend a group of the SAME source");
            }
            Map<String, Owned> parentMembers = new LinkedHashMap<>();
            gatherGroupMembers(parentIface, source, resolver, parentMembers, visited);
            for (Map.Entry<String, Owned> entry : parentMembers.entrySet()) {
                Owned existing = into.get(entry.getKey());
                if (existing != null && !existing.owner().equals(entry.getValue().owner())) {
                    throw new RouteTableException(
                            "name conflict between group '"
                                    + iface.getQName()
                                    + "'s parents: method '"
                                    + entry.getKey()
                                    + "' is declared on both "
                                    + existing.owner()
                                    + " and "
                                    + entry.getValue().owner());
                }
                into.put(entry.getKey(), entry.getValue());
            }
        }
        for (KekropPlainMethod own : iface.getDeclaredMethods()) {
            // The declaring interface's own member always wins over an inherited one of the same
            // name —
            // that is an ordinary override, not the "different parents" conflict this check guards.
            into.put(own.getName(), new Owned(own, iface.getQName()));
        }
    }

    @NotNull
    private static String describeSource(@Nullable ParameterSource source) {
        return source == null ? "no recognized" : source.toString();
    }

    /**
     * Whether {@code iface} IS {@link #PAGE_QUERY_QNAME} itself, or extends it (directly or
     * transitively) through its own {@code extends} chain (WEB-HANDLER-PAGEQUERY-1) — exactly the
     * condition under which the generated
     * dispatcher must call {@code PageQueryValidator#collectViolations}, in the route method's own
     * collected validation stage, before the route method runs (WEB-HANDLER-VALIDATION-1).
     * Walks the SAME {@code extends} chain {@link #gatherGroupMembers} walks, but tests ANCESTRY rather
     * than gathering members, so it never re-derives the "same source" / cycle rules that method's own
     * javadoc already covers — {@code resolver} is expected to already have proven every entry
     * resolvable ({@link #buildParameters}/{@link #resolveGroupParameter} already ran the group
     * validation for this exact interface before this method is ever reached from a live dispatch).
     *
     * <p>Package-private ({@code DispatcherGenerator}) — reused there, not re-derived.
     */
    static boolean isPageQueryGroup(
            @NotNull KekropInterface iface, @NotNull Function<String, KekropClass<?>> resolver) {
        return isPageQueryGroup(iface, resolver, new HashSet<>());
    }

    private static boolean isPageQueryGroup(
            @NotNull KekropInterface iface,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> visited) {
        if (PAGE_QUERY_QNAME.equals(iface.getQName())) {
            return true;
        }
        if (!visited.add(iface.getQName())) {
            return false;
        }
        for (KekropComplexType parentType : iface.getInterfaceList()) {
            KekropClass<?> parent = resolver.apply(parentType.getName());
            if (parent instanceof KekropInterface parentIface
                    && isPageQueryGroup(parentIface, resolver, visited)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a group member of {@code source} may be a {@code List<T>}: the repeated occurrences of a query
     * key, or the comma-separated items of a header ({@code WEB-HANDLER-BINDING-4}). Cookie and path members
     * never may be. */
    static boolean allowsList(@NotNull ParameterSource source) {
        return source == ParameterSource.QUERY || source == ParameterSource.HEADER;
    }

    /** Whether {@code member} is declared as a {@code java.util.List}. The type-argument count is not checked
     * here: the member binding of the route table build checks it, and the dispatcher generators that ask this
     * run that binding for the same member first. */
    static boolean isListMember(@NotNull KekropPlainMethod member) {
        return member.getReturnType().getType() instanceof KekropComplexType complex
                && LIST.equals(complex.getName());
    }

    @NotNull
    private static RouteParameter bindMember(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod routeMethod,
            @NotNull KekropPlainMethod member,
            @NotNull String owner,
            @NotNull ParameterSource source,
            @NotNull Function<String, KekropClass<?>> resolver) {
        String site =
                controller.getQName()
                        + "#"
                        + routeMethod.getName()
                        + "() (group member "
                        + owner
                        + "#"
                        + member.getName()
                        + "())";
        KekropAnnotation binding = findMemberBinding(member, source);
        String key = resolveMemberKey(member, source, binding);

        KekropReturnType returnType = member.getReturnType();
        // Nullability is a DECLARATION annotation on the member itself, never a type annotation on
        // its
        // return type (kekrop-bytecode never populates a type's annotation map — see
        // WEB-HANDLER-NULLABILITY-1).
        boolean nullableAnnotated = hasAnnotationNamed(member.getAnnotationMap(), NULLABLE);
        KekropType declaredType = returnType.getType();
        boolean repeated = false;
        KekropType elementType = declaredType;
        if (allowsList(source)
                && declaredType instanceof KekropComplexType complex
                && LIST.equals(complex.getName())) {
            if (complex.getArgumentList().size() != 1) {
                throw new RouteTableException(
                        "route "
                                + site
                                + ": a List "
                                + source
                                + " member must"
                                + " declare exactly one type argument (List<T>)");
            }
            repeated = true;
            elementType = firstArgumentType(complex);
        }
        String typeName = elementType.getName();
        if (!ACCEPTED_MEMBER_TYPES.contains(typeName) && !isEnum(elementType, resolver)) {
            throw new RouteTableException(
                    "route "
                            + site
                            + ": type '"
                            + typeName
                            + "' is outside the"
                            + " accepted set for a "
                            + source
                            + " parameter (String, int/Integer, long/Long,"
                            + " boolean/Boolean, BigDecimal, LocalDate, Instant, or an enum"
                            + (allowsList(source) ? ", or List<T> of those" : "")
                            + ")");
        }

        String def = null;
        boolean hasDefault = false;
        if (source == ParameterSource.QUERY && binding != null) {
            String raw = readStringParam(binding, "def", NO_DEFAULT);
            if (!NO_DEFAULT.equals(raw)) {
                validateParsableDefault(site, raw, typeName);
                def = raw;
                hasDefault = true;
            }
        }
        boolean nullable = nullableAnnotated || hasDefault;
        String docText = docTextOf(member.getAnnotationMap());
        return new RouteParameter(
                source, key, typeName, nullable, repeated, def, owner, docText, null);
    }

    /**
     * The {@code @Doc} text carried by {@code map}'s own owner, or {@code null} when none is present.
     * Package-private ({@code OpenApiFragmentGenerator}) — the single home for reading
     * {@code @Doc} off an annotation map; {@code OpenApiFragmentGenerator} reuses this exact method for
     * every placement it renders (controller, route method, {@code @Body} parameter, DTO field) rather
     * than keeping its own copy, so the two can never drift apart the day {@code @Doc} itself grows a
     * new member. Read directly off {@link #bindMember}'s own member at binding time — never
     * reconstructed afterward (the unsafe approach declined: an explicit
     * {@code @Query(value = ...)} can make {@link #deriveKey}'s own derived key diverge from the
     * member's own name, which would make a key-matching lookup silently attach the wrong text, or
     * none).
     */
    @Nullable
    static String docTextOf(@NotNull ReadOnlyKekropAnnotationMap map) {
        KekropAnnotation doc = findAnnotation(map, DOC);
        return doc == null ? null : readStringParam(doc, "value", "");
    }

    @NotNull
    private static KekropType firstArgumentType(@NotNull KekropComplexType listType) {
        KekropTypeArgument argument = listType.getArgumentList().getFirst();
        return argument.getType();
    }

    /**
     * The explicit {@code @Query}/{@code @Header}/{@code @Cookie} annotation carried by {@code member},
     * for {@code source}'s own per-member annotation type — {@code null} for {@link
     * ParameterSource#PATH} (which carries no per-member annotation at all, D2) or when {@code member}
     * declares none. Package-private ({@link GroupImplementationGenerator}, {@link
     * DispatcherGenerator}, {@link SocketDispatcherGenerator}) — the one place this lookup happens; a
     * caller that also needs the annotation itself (to read {@code def}, as {@link #bindMember} and
     * {@code GroupImplementationGenerator#describeMember} both do) calls this once and reuses the
     * result, rather than resolving it a second time.
     */
    @Nullable
    static KekropAnnotation findMemberBinding(
            @NotNull KekropPlainMethod member, @NotNull ParameterSource source) {
        return switch (source) {
            case QUERY -> findAnnotation(member.getAnnotationMap(), QUERY);
            case HEADER -> findAnnotation(member.getAnnotationMap(), HEADER);
            case COOKIE -> findAnnotation(member.getAnnotationMap(), COOKIE);
            default -> null;
        };
    }

    /**
     * A group member's own raw-map key (WEB-HANDLER-BINDING-8): the explicit {@code value} carried by {@code binding}
     * (the annotation {@link #findMemberBinding} resolves for this exact member/source pair) when non-empty,
     * {@link #deriveKey} otherwise. Package-private — the ONE key-resolution rule every one of {@link
     * #bindMember}, {@code GroupImplementationGenerator#describeMember}, {@code
     * DispatcherGenerator#buildGroupArgument} and {@code SocketDispatcherGenerator#describeGroup} must
     * call. The rule used to be computed independently at all four of those
     * sites: two of them (this method's own two callers above) already honoured the explicit name, the
     * other two silently ignored it and always fell back to {@link #deriveKey} — the SAME shape as the
     * earlier defects of one rule re-derived instead of reused,
     * this time losing the "honour the explicit name" step at two of its four copies.
     *
     * @param binding the annotation {@link #findMemberBinding} already resolved for this exact
     *                {@code member}/{@code source} pair — never re-resolved here, so a caller that also
     *                needs the annotation for its own purpose (e.g. reading {@code def}) never pays for
     *                or risks a second, possibly-diverging lookup
     */
    @NotNull
    static String resolveMemberKey(
            @NotNull KekropPlainMethod member,
            @NotNull ParameterSource source,
            @Nullable KekropAnnotation binding) {
        String explicitKey = binding == null ? "" : readStringParam(binding, "value", "");
        return !explicitKey.isEmpty() ? explicitKey : deriveKey(member.getName(), source);
    }

    /**
     * Package-private ({@link GroupImplementationGenerator}) — the identical key-derivation
     * rule (WEB-HANDLER-BINDING-8) must produce the SAME key here and at
     * generation time; reusing this one method is what guarantees that, rather than a second copy that
     * could silently drift.
     */
    @NotNull
    static String deriveKey(@NotNull String memberName, @NotNull ParameterSource source) {
        // PATH: the template segment name is the method name itself, unmodified (PathGroup carries
        // no
        // per-member annotation at all — every method IS a path parameter, WEB-GROUP-12).
        // QUERY/COOKIE: unchanged, per Query's own javadoc ("no snake_case transform here").
        // HEADER: kebab-case, the usual HTTP header spelling.
        return source == ParameterSource.HEADER ? toKebabCase(memberName) : memberName;
    }

    @NotNull
    private static String toKebabCase(@NotNull String camelCase) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < camelCase.length(); i++) {
            char c = camelCase.charAt(i);
            boolean newWord =
                    i > 0
                            && Character.isUpperCase(c)
                            && !Character.isUpperCase(camelCase.charAt(i - 1));
            if (newWord) {
                result.append('-');
            }
            if (i == 0 || newWord) {
                result.append(Character.toUpperCase(c));
            } else {
                result.append(Character.toLowerCase(c));
            }
        }
        return result.toString();
    }

    /** Package-private: {@code GroupImplementationGenerator} may reach a group member before the route table does. */
    static void validateParsableDefault(
            @NotNull String site, @NotNull String raw, @NotNull String typeName) {
        try {
            switch (typeName) {
                case "int", "java.lang.Integer" -> Integer.parseInt(raw);
                case "long", "java.lang.Long" -> Long.parseLong(raw);
                case "boolean", "java.lang.Boolean" -> {
                    if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw)) {
                        throw new NumberFormatException(raw);
                    }
                }
                case "java.math.BigDecimal" -> new java.math.BigDecimal(raw);
                case "java.time.LocalDate" -> java.time.LocalDate.parse(raw);
                case "java.time.Instant" -> java.time.Instant.parse(raw);
                default -> {
                    // String and enum defaults cannot fail to parse (a String default is always
                    // itself; an enum default is validated against its constant set the same way a
                    // resolved-at-runtime lookup would be, out of the build-time-parse
                    // scope — names only the type-parse failure, e.g. "abc" on an int).
                }
            }
        } catch (RuntimeException e) {
            throw new RouteTableException(
                    "route "
                            + site
                            + ": @Query(def = \""
                            + raw
                            + "\") does not"
                            + " parse into type '"
                            + typeName
                            + "'",
                    e);
        }
    }

    // === path-template <-> @PathGroup consistency
    // ====================================================

    /** Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived. */
    static void checkPathTemplateMatch(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull String path,
            @NotNull List<RouteParameter> parameters) {
        Set<String> templateNames = extractTemplateNames(path);
        Set<String> pathParamKeys = new TreeSet<>();
        for (RouteParameter parameter : parameters) {
            if (parameter.source() == ParameterSource.PATH) {
                pathParamKeys.add(parameter.key());
            }
        }
        Set<String> onlyInTemplate = new TreeSet<>(templateNames);
        onlyInTemplate.removeAll(pathParamKeys);
        Set<String> onlyInGroup = new TreeSet<>(pathParamKeys);
        onlyInGroup.removeAll(templateNames);
        if (!onlyInTemplate.isEmpty() || !onlyInGroup.isEmpty()) {
            throw new RouteTableException(
                    "route "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "() path '"
                            + path
                            + "': path templates and the @PathGroup member set disagree —"
                            + " template segment(s) with no matching @PathGroup method: "
                            + onlyInTemplate
                            + "; @PathGroup method(s) with no matching template segment: "
                            + onlyInGroup);
        }
    }

    /**
     * Every {@code {template}} placeholder name declared in {@code path}, in ascending order — the
     * segment-splitting half of {@link #checkPathTemplateMatch}'s own derivation, factored out so a
     * SECOND caller with its own template-vs-member consistency check to run (a {@code @Socket} class's
     * path, spanning every callback method of the class rather than one route — {@code
     * SocketDispatcherGenerator}) reuses this exact extraction rather than re-deriving it: two
     * copies of one derivation drift the first time the template syntax gains anything.
     * <p>
     * Package-private ({@code SocketDispatcherGenerator}) — reused, not re-derived.
     *
     * @param path the joined, slash-normalized route or socket path, never {@code null}
     * @return every template placeholder name the path declares, never {@code null}
     */
    @NotNull
    static Set<String> extractTemplateNames(@NotNull String path) {
        Set<String> templateNames = new TreeSet<>();
        for (String segment : path.split("/")) {
            if (segment.startsWith("{") && segment.endsWith("}") && segment.length() > 2) {
                templateNames.add(segment.substring(1, segment.length() - 1));
            }
        }
        return templateNames;
    }

    // === return type / Response<T> unwrap / success code
    // =============================================

    /**
     * The resolved return of a route method, from which the generated code and the OpenAPI document are both
     * built. Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived.
     *
     * @param typeName the erased name of the effective body type ({@code T} of a {@code Response<T>} or
     *             {@code Outcome<T, R>}), or {@code "void"}
     * @param nullable the method is marked {@code @Nullable}, so a {@code null} body answers {@code 404}
     * @param type the full, generic-argument-carrying type node this return actually resolves to —
     * the same node {@code typeName} was already erased from, kept alongside
     *             it so a caller that needs {@code KekropPage<UserResponse>}'s own {@code UserResponse}
     *             argument (never visible from {@code typeName} alone) never has to re-walk the method's
     *             own return type a second time. {@code null} only for the {@code isVoid} case, which
     *             carries no type node of its own at all.
     * @param isVoid the method returns nothing, so there is no result to read
     * @param bodilessSuccess a success is a {@code 204} without a body: a {@code void} method, or one returning
     *             {@code Outcome<Void, R>}, which still has a result to read (WEB-HANDLER-OUTCOME-20). Not
     *             {@code Response<Void>}, whose {@code null} body answers {@code 404}.
     */
    record ReturnInfo(
            @NotNull String typeName,
            boolean nullable,
            boolean isVoid,
            boolean bodilessSuccess,
            @Nullable KekropType type) {}

    /**
     * Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived. Resolves
     * no class by qualified name (a {@code Response<T>}'s own {@code T}/{@code Void} unwrap is purely
     * structural), so — unlike its sibling helpers in this file — it needs no resolver argument at all.
     * The success body type of an {@code Outcome<T, R>} is its {@code T}, unwrapped exactly as a
     * {@code Response<T>}'s (WEB-HANDLER-OUTCOME-3); the refusal type {@code R} is read by
     * {@link OutcomeSupport}, not here.
     *
     * @param controller the controller class, for the error site
     * @param method     the route method
     * @return the effective body type with its nullability, void-ness and whether a success has a body, never
     *         {@code null}
     * @throws RouteTableException if the type argument of a {@code Response} or {@code Outcome} is missing,
     *                             a wildcard or {@code Object}; if a {@code Void} body is not {@code @Nullable}
     *                             (an {@code Outcome<Void, R>} needs none, WEB-HANDLER-OUTCOME-20); or if an
     *                             {@code Outcome} route is {@code @Nullable} (WEB-HANDLER-OUTCOME-11)
     */
    @NotNull
    static ReturnInfo resolveReturnInfo(
            @NotNull KekropPlainClass controller, @NotNull KekropPlainMethod method) {
        KekropReturnType returnType = method.getReturnType();
        KekropType declared = returnType.getType();
        // Nullability is a DECLARATION annotation on the method itself, never a type annotation on
        // its
        // return type (kekrop-bytecode never populates a type's annotation map — see
        // WEB-HANDLER-NULLABILITY-1).
        // Before this fix nullableAnnotated was always false, so appendSuccessOrNotFound
        // (DispatcherGenerator)
        // never emitted the null -> 404 branch for any genuinely @Nullable controller return, and a
        // Response<Void>/Void return (which can only ever be null) always failed the check below.
        boolean nullableAnnotated = hasAnnotationNamed(method.getAnnotationMap(), NULLABLE);
        if (declared instanceof org.kekrop.model.ast.type.simple.KekropSimpleType simple
                && simple.is(
                        org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum.VOID)) {
            return new ReturnInfo("void", false, true, true, null);
        }
        KekropType effective = declared;
        boolean outcome =
                declared instanceof KekropComplexType complexOutcome
                        && OutcomeSupport.OUTCOME_QNAME.equals(complexOutcome.getName());
        if (outcome && nullableAnnotated) {
            // A refusal is the way a route says "not there" (WEB-HANDLER-OUTCOME-11).
            throw new RouteTableException(
                    routeSite(controller, method)
                            + ": a route returning Outcome must not"
                            + " be marked @Nullable: a refusal is the way a route says that something is not there, and a"
                            + " null Outcome stays refused (WEB-HANDLER-OUTCOME-11)");
        }
        if (declared instanceof KekropComplexType complex
                && (outcome || RESPONSE.equals(complex.getName()))) {
            // The success body type is the first argument of both: Outcome<T, R> carries a
            // Response<T>
            // (WEB-HANDLER-OUTCOME-3).
            String shape = outcome ? "Outcome" : "Response";
            if (complex.getArgumentList().size() != (outcome ? 2 : 1)) {
                throw new RouteTableException(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "(): "
                                + shape
                                + " must declare exactly "
                                + (outcome ? "two type arguments" : "one type argument"));
            }
            KekropTypeArgument argument = complex.getArgumentList().getFirst();
            if (argument.getType() instanceof KekropWildcardType) {
                throw new RouteTableException(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "(): "
                                + shape
                                + "<?> is not allowed — a concrete generic argument is mandatory");
            }
            if (OBJECT.equals(argument.getType().getName())) {
                throw new RouteTableException(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "(): "
                                + shape
                                + "<Object> is not allowed — a concrete generic argument is mandatory");
            }
            effective = argument.getType();
        }
        String typeName = effective.getName();
        boolean bodilessOutcome = outcome && VOID_WRAPPER.equals(typeName);
        if (VOID_WRAPPER.equals(typeName) && !nullableAnnotated && !bodilessOutcome) {
            throw new RouteTableException(
                    "route "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "(): return type '"
                            + typeName
                            + "' can only ever be null, but the method's own"
                            + " return type carries no @Nullable — mark it @Nullable (e.g. @Nullable"
                            + " Response<Void>)");
        }
        return new ReturnInfo(typeName, nullableAnnotated, false, bodilessOutcome, effective);
    }

    /**
     * The status of a route's success answer. A bodiless success is {@code 204} whatever {@code @Status} says.
     * Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived, so that the dispatcher and the
     * OpenAPI document cannot disagree.
     *
     * @param method     the route method, read for {@code @Status}, never {@code null}
     * @param returnInfo the resolved return of {@code method}, never {@code null}
     * @return {@code 204} for a bodiless success, else the {@code @Status} value, else {@code 200}
     */
    static int resolveSuccessCode(
            @NotNull KekropPlainMethod method, @NotNull ReturnInfo returnInfo) {
        if (returnInfo.bodilessSuccess()) {
            return 204;
        }
        KekropAnnotation status = findAnnotation(method.getAnnotationMap(), STATUS);
        if (status != null) {
            return readIntParam(status, 200);
        }
        return 200;
    }

    // === failure codes
    // =================================================================================

    /**
     * Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived. Takes a
     * {@code resolver} rather than a preloaded {@code Map} for the same reason {@link #buildParameters}
     * does.
     *
     * <p>The set of statuses is specified by WEB-HANDLER-FAILURECODES-1 to -9. Besides computing the set,
     * this method fails the build on a malformed {@code @ErrorCode} of a declared {@code throws} type,
     * even when that type's status is not tracked here (WEB-HANDLER-ERRORCODES-2).
     *
     * @param method         the route method, never {@code null}
     * @param interceptors   the route's applied interceptors in run order ({@link #resolveInterceptors}),
     *                       never {@code null}; their {@code before(...)} {@code throws} types count like
     *                       the method's own (WEB-HANDLER-FAILURECODES-6)
     * @param resolver       resolves a class by qualified name, returns {@code null} when unknown; the
     *                       function itself is never {@code null}
     * @param parameters     the route's parameters ({@link #buildParameters}), never {@code null}
     * @param returnNullable whether the route's effective return type carries {@code @Nullable}; if so
     *                       the set includes 404 (WEB-HANDLER-FAILURECODES-3)
     * @param idempotent     the route's {@code @Idempotent}, or {@code null} without it; if present the set
     *                       includes 400 and 409, and 422 unless its request fingerprint is off
     *                       (WEB-HANDLER-FAILURECODES-10)
     * @return a new mutable ascending set of status codes, never {@code null}, never empty (always holds 500)
     * @throws RouteTableException if a declared {@code throws} type carries a malformed {@code @ErrorCode}
     *                             anywhere in its superclass chain
     */
    @NotNull
    static SortedSet<Integer> resolveFailureCodes(
            @NotNull KekropPlainMethod method,
            @NotNull List<InterceptorApplication> interceptors,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull List<RouteParameter> parameters,
            boolean returnNullable,
            @Nullable IdempotentRoute idempotent) {
        SortedSet<Integer> codes = new TreeSet<>();
        // Always reachable: an unhandled exception maps to 500.
        codes.add(500);
        if (idempotent != null) {
            // A malformed or missing key (400), a key still in progress (409) and, only while the
            // request is
            // fingerprinted, a key reused with another request (422); the 500 above also covers the
            // refused
            // cookie (WEB-HANDLER-FAILURECODES-10).
            codes.add(400);
            codes.add(409);
            if (idempotent.requestFingerprint()) {
                codes.add(422);
            }
        }
        for (String throwableQName : declaredThrowableQNames(method, interceptors)) {
            Integer code = resolveStatusCode(throwableQName, resolver, new HashSet<>());
            if (code != null) {
                codes.add(code);
            }
            // Build-time validation only: resolveErrorCode
            // fails the build here on a malformed @ErrorCode value anywhere in this declared
            // throwable's
            // own chain, regardless of whether the resolved status above is one this route table
            // itself
            // ends up tracking — the SAME walk kekrop-web-handler's dispatcher generators reuse at
            // generation time (never a second, independently-validated copy), just run one call
            // earlier.
            resolveErrorCode(throwableQName, resolver, new HashSet<>());
        }
        boolean hasValueParam = false;
        boolean hasConvertiblePathParam = false;
        boolean hasBodyParam = false;
        for (RouteParameter parameter : parameters) {
            switch (parameter.source()) {
                case QUERY, HEADER, COOKIE -> hasValueParam = true;
                // A String path variable converts by definition; any other type can fail to.
                case PATH ->
                        hasConvertiblePathParam |= !STRING_TYPE.equals(parameter.javaTypeName());
                case BODY -> hasBodyParam = true;
                default -> {}
            }
        }
        if (hasValueParam) {
            // A query/header/cookie value that is missing, unconvertible or out of range answers
            // ONE
            // 422 INVALID_PARAMETER (DispatcherGenerator#buildValidationStage); PageQuery's range
            // check is
            // a member of that same response, so it needs no condition of its own
            // (WEB-HANDLER-FAILURECODES-2).
            codes.add(422);
        }
        if (hasConvertiblePathParam) {
            // A path value that cannot be converted answers the standard 404.
            codes.add(404);
        }
        if (hasBodyParam) {
            // The only automatic 400 left: a malformed JSON body or malformed multipart framing
            // (the @Body is out of the 422 contract's scope, its 400 stays).
            codes.add(400);
            // A content-type mismatch against the resolved JSON/multipart shape is always a 415.
            codes.add(415);
            // A body that exceeds the effective size cap is always a 413: a
            // multipart body has always been able to answer this, via kekrop-web-core's own
            // MultipartParser (WEB-HANDLER-MULTIPART-2); a non-multipart body can now answer it
            // too, enforced ahead of
            // this generated code entirely — the global web.max-body-size-bytes cap, narrowed by a
            // per-route @MaxBodySize override where one is declared. Every body-binding route
            // reaches this status regardless of which of the two paths its own body takes, so the
            // check
            // here stays exactly the existing hasBodyParam test — never re-split by multipart
            // shape.
            codes.add(413);
            // A body read below the minimum data rate answers 408 REQUEST_TIMEOUT
            // (WEB-HANDLER-FAILURECODES-7).
            // Declared for every body-taking route regardless of the runtime rate setting: the
            // document
            // describes what the route can answer, not how this deployment is configured.
            codes.add(408);
        }
        if (OpenApiFragmentGenerator.hasCheckedJsonBody(method, resolver)) {
            // A JSON DTO or List body is checked for required members right after it is read and
            // answers
            // 422 INVALID_BODY (WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-BODYVALIDATION-1).
            codes.add(422);
        }
        if (returnNullable) {
            // @Nullable + null -> 404.
            codes.add(404);
        }
        return codes;
    }

    // === request-body size cap ================================================

    /**
     * Resolves {@code @MaxBodySize} on {@code method}'s own declaration, or {@code null} when it
     * declares none — a route with no annotation keeps using the server's own configured global default
     * ({@code web.max-body-size-bytes}), and this method contributes nothing further for it.
     *
     * <p>Build ERROR for a non-positive value (WEB-HANDLER-MAXBODYSIZE-2) and for a multipart body
     * (WEB-HANDLER-MAXBODYSIZE-3).
     *
     * <p>Package-private ({@code DispatcherGenerator}) — reused, not re-derived: the generator that
     * actually folds the resolved value into the generated {@code RouteTable.Builder#route(...)} call
     * must resolve the identical value the whole-application build already validated.
     *
     * @param parameters the ALREADY-BUILT parameter list for this exact (controller, method) pair
     *                   ({@link #buildParameters}) — reused to find the route's own {@code @Body}
     *                   parameter, if any, never re-scanned from the method's own parameters a second
     *                   time
     */
    @Nullable
    static Long resolveMaxBodySizeBytes(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull List<RouteParameter> parameters,
            @NotNull Function<String, KekropClass<?>> resolver) {
        KekropAnnotation annotation = findAnnotation(method.getAnnotationMap(), MAX_BODY_SIZE);
        if (annotation == null) {
            return null;
        }
        long value = readLongParam(annotation, 0L);
        if (value <= 0) {
            throw new RouteTableException(
                    routeSite(controller, method)
                            + ": @MaxBodySize value must be strictly positive, got "
                            + value
                            + " (MaxBodySize's own javadoc: \"a non-positive value has no honest reading as a"
                            + " body-size limit\")");
        }
        String bodyTypeName = findBodyTypeName(parameters);
        if (bodyTypeName != null && OpenApiFragmentGenerator.isMultipart(bodyTypeName, resolver)) {
            throw new RouteTableException(
                    routeSite(controller, method)
                            + ": @MaxBodySize does not apply to a multipart route — a multipart request body is"
                            + " governed by its own, independently configured upload limits (MaxBodySize's own"
                            + " javadoc)");
        }
        return value;
    }

    // === @Idempotent (WEB-HANDLER-IDEMPOTENT-1, -2, -4, -13, -14)
    // ====================================

    /**
     * What an {@code @Idempotent} route resolves to.
     *
     * @param required           whether the key header is mandatory
     * @param keep               how long the response is kept
     * @param requestFingerprint whether the request is fingerprinted; an absent member resolves to
     *                           {@code true} (WEB-HANDLER-IDEMPOTENT-16). It decides the store call the
     *                           dispatcher generates (-17), the multipart refusal (-13) and the 422 of the
     *                           failure codes and of the OpenAPI operation (WEB-HANDLER-FAILURECODES-10)
     * @param scopeMarkerQName   the marker of the one interceptor whose produced value names the key's
     *                           scope, {@code null} when the scope is the route itself
     *                           (WEB-HANDLER-IDEMPOTENT-4)
     */
    record IdempotentRoute(
            boolean required,
            @NotNull Duration keep,
            boolean requestFingerprint,
            @Nullable String scopeMarkerQName) {}

    /**
     * Build ERROR for an {@code @Idempotent} method that carries no verb annotation at all
     * (WEB-HANDLER-IDEMPOTENT-1): without a verb no route reads it, so the annotation would silently do
     * nothing. A verb other than {@code @Post}, {@code @Put} or {@code @Patch} is refused per verb
     * occurrence, in {@link #resolveIdempotent}. Package-private
     * ({@code DispatcherGenerator}, {@code OpenApiFragmentGenerator}).
     *
     * @param controller the controller whose declared methods are checked
     * @throws RouteTableException on the first such method
     */
    static void checkIdempotentHasAVerb(@NotNull KekropPlainClass controller) {
        for (KekropPlainMethod method : controller.getDeclaredMethods()) {
            if (findAnnotation(method.getAnnotationMap(), IDEMPOTENT) == null) {
                continue;
            }
            boolean hasVerb = false;
            for (HttpVerb verb : HttpVerb.values()) {
                hasVerb |= !verbOccurrences(method, verb).isEmpty();
            }
            if (!hasVerb) {
                throw new RouteTableException(
                        routeSite(controller, method)
                                + ": @Idempotent qualifies a route, but"
                                + " this method carries no verb annotation; put it on a @Post, @Put or @Patch route");
            }
        }
    }

    /**
     * Build ERROR for a {@code @DownloadType} on a method that carries no verb annotation
     * (WEB-HANDLER-OPENAPI-27): no route reads it, so it would be silently undocumented. Package-private
     * ({@code OpenApiFragmentGenerator}).
     *
     * @param controller the class whose declared methods are checked
     * @throws RouteTableException on the first such method
     */
    static void checkDownloadTypeOnlyOnRoutes(@NotNull KekropPlainClass controller) {
        for (KekropPlainMethod method : controller.getDeclaredMethods()) {
            if (findAnnotation(method.getAnnotationMap(), DOWNLOAD_TYPE) == null) {
                continue;
            }
            boolean hasVerb = false;
            for (HttpVerb verb : HttpVerb.values()) {
                hasVerb |= !verbOccurrences(method, verb).isEmpty();
            }
            if (!hasVerb) {
                throw new RouteTableException(
                        routeSite(controller, method)
                                + ": @DownloadType names the media types of a route, but this method"
                                + " carries no verb annotation, so it would be silently undocumented");
            }
        }
    }

    /**
     * The media types of the success response of a route that returns a {@code DownloadFile}, in the order
     * the OpenAPI document lists them: the entries of {@code @DownloadType} as written, else
     * {@code application/octet-stream} (WEB-HANDLER-OPENAPI-24 to -26). Validates the annotation
     * (WEB-HANDLER-OPENAPI-28 to -32). Package-private ({@code OpenApiFragmentGenerator}).
     *
     * @param controller the controller class, for the error site
     * @param method     the route method
     * @param returnInfo the resolved return of the route
     * @return the media types, or {@code null} when the route does not return a {@code DownloadFile}
     * @throws RouteTableException when {@code @DownloadType} is misplaced or invalid
     */
    @Nullable
    static List<String> downloadMediaTypes(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull ReturnInfo returnInfo) {
        KekropAnnotation annotation = findAnnotation(method.getAnnotationMap(), DOWNLOAD_TYPE);
        boolean download = DOWNLOAD_FILE.equals(returnInfo.typeName());
        if (annotation == null) {
            return download ? List.of(DEFAULT_DOWNLOAD_MEDIA_TYPE) : null;
        }
        String site = routeSite(controller, method) + ": @DownloadType";
        if (!download) {
            throw new RouteTableException(
                    site
                            + " names the media types of a route that returns a DownloadFile, but this route"
                            + " returns '"
                            + returnInfo.typeName()
                            + "'");
        }
        KekropAnnotationParameter param = annotation.getValues().get("value");
        List<String> entries = new ArrayList<>();
        if (param != null) {
            for (Object value : param.getValues()) {
                entries.add(String.valueOf(value));
            }
        }
        if (entries.isEmpty()) {
            throw new RouteTableException(
                    site
                            + " must name at least one media type: an empty list describes no response");
        }
        Set<String> seen = new HashSet<>();
        for (String entry : entries) {
            if (entry.isBlank()) {
                throw new RouteTableException(site + " entry '" + entry + "' is blank");
            }
            if (!MEDIA_TYPE.matcher(entry).matches()) {
                throw new RouteTableException(
                        site
                                + " entry '"
                                + entry
                                + "' is not a well-formed type/subtype media type (no parameter, wildcard"
                                + " or whitespace)");
            }
            if (!seen.add(entry.toLowerCase(java.util.Locale.ROOT))) {
                throw new RouteTableException(
                        site + " entry '" + entry + "' is a duplicate, ignoring case");
            }
        }
        return List.copyOf(entries);
    }

    /**
     * Resolves {@code @Idempotent} on the route occurrence of {@code method} under {@code verb}, or
     * {@code null} when the method does not carry it. Build ERROR when the verb is not {@code POST},
     * {@code PUT} or {@code PATCH}, when {@code keep} is not a positive ISO-8601 duration the store accepts, when the
     * {@code @Body} is multipart and the request fingerprint is on, when the route returns a
     * {@code DownloadFile}, and when two interceptors produce an {@code IdempotencyScope}. With the
     * fingerprint off no raw body is read, so a multipart body, the route's own or an interceptor's, is
     * accepted (WEB-HANDLER-IDEMPOTENT-13).
     *
     * <p>Package-private ({@code DispatcherGenerator}, {@code OpenApiFragmentGenerator}) — reused, not
     * re-derived, so the route table, the dispatcher and the OpenAPI operation cannot disagree.
     *
     * @param controller   the controller declaring {@code method}, for the error site
     * @param method       the route method
     * @param verb         the verb of the route occurrence being resolved
     * @param parameters   the route's parameters ({@link #buildParameters}), never {@code null}
     * @param interceptors the route's applied interceptors in run order ({@link #resolveInterceptors})
     * @param returnInfo   the resolved return type of {@code method}
     * @param resolver     resolves a class by its qualified name
     * @return the resolved route, or {@code null} when {@code method} does not carry the annotation
     * @throws RouteTableException in each of the build-error cases above, and when an interceptor's
     *                             {@code before(...)} binds a multipart {@code @Body} while the request
     *                             fingerprint is on (WEB-HANDLER-IDEMPOTENT-13)
     */
    @Nullable
    static IdempotentRoute resolveIdempotent(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull HttpVerb verb,
            @NotNull List<RouteParameter> parameters,
            @NotNull List<InterceptorApplication> interceptors,
            @NotNull ReturnInfo returnInfo,
            @NotNull Function<String, KekropClass<?>> resolver) {
        KekropAnnotation annotation = findAnnotation(method.getAnnotationMap(), IDEMPOTENT);
        if (annotation == null) {
            return null;
        }
        String site = routeSite(controller, method);
        if (verb != HttpVerb.POST && verb != HttpVerb.PUT && verb != HttpVerb.PATCH) {
            throw new RouteTableException(
                    site
                            + ": @Idempotent is allowed only on a @Post, @Put or @Patch route, but this"
                            + " method is also a "
                            + verb
                            + " route (each verb occurrence is a route)");
        }
        String keepText = readStringParam(annotation, "keep", "PT24H");
        Duration keep = parseKeep(site, keepText);
        KekropAnnotationParameter requiredParam = annotation.getValues().get("required");
        boolean required =
                requiredParam == null || !(requiredParam.getValue() instanceof Boolean b) || b;
        // An absent member is true (WEB-HANDLER-IDEMPOTENT-16).
        KekropAnnotationParameter fingerprintParam =
                annotation.getValues().get("requestFingerprint");
        boolean requestFingerprint =
                fingerprintParam == null
                        || !(fingerprintParam.getValue() instanceof Boolean f)
                        || f;

        // Without a fingerprint no raw body is read, so a multipart body is no problem
        // (WEB-HANDLER-IDEMPOTENT-13).
        String bodyTypeName = findBodyTypeName(parameters);
        if (requestFingerprint
                && bodyTypeName != null
                && OpenApiFragmentGenerator.isMultipart(bodyTypeName, resolver)) {
            throw new RouteTableException(
                    site
                            + ": an @Idempotent route takes no multipart body ('"
                            + bodyTypeName
                            + "'): the request fingerprint needs the raw body bytes, which would buffer the upload");
        }
        // An interceptor binding a multipart @Body would consume the stream before the fingerprint
        // reads the
        // bytes, so a different upload under one key would replay (WEB-HANDLER-IDEMPOTENT-13).
        for (InterceptorApplication application : interceptors) {
            if (!requestFingerprint) {
                break;
            }
            for (KekropMethodParameter beforeParameter :
                    application.beforeMethod().getParameterList()) {
                if (findAnnotation(beforeParameter.getAnnotationMap(), BODY) != null
                        && OpenApiFragmentGenerator.isMultipart(
                                beforeParameter.getType().getName(), resolver)) {
                    throw new RouteTableException(
                            site
                                    + ": an @Idempotent route takes no multipart body, but the"
                                    + " interceptor '"
                                    + application.interceptorClass().getQName()
                                    + "' binds the multipart"
                                    + " @Body '"
                                    + beforeParameter.getType().getName()
                                    + "' in before(...): it would consume"
                                    + " the upload before the request fingerprint reads the body");
                }
            }
        }
        if (DOWNLOAD_FILE.equals(returnInfo.typeName())) {
            throw new RouteTableException(
                    site
                            + ": an @Idempotent route cannot return a DownloadFile: a streamed"
                            + " download cannot be stored, so it could not be replayed");
        }

        InterceptorApplication scopeProducer = null;
        for (InterceptorApplication application : interceptors) {
            String produced = application.producedTypeName();
            if (produced == null
                    || !implementsInterface(
                            produced, IDEMPOTENCY_SCOPE, resolver, new HashSet<>())) {
                continue;
            }
            if (scopeProducer != null) {
                throw new RouteTableException(
                        site
                                + ": two interceptors of an @Idempotent route produce an"
                                + " IdempotencyScope ('"
                                + scopeProducer.interceptorClass().getQName()
                                + "' via marker "
                                + scopeProducer.markerQName()
                                + " and '"
                                + application.interceptorClass().getQName()
                                + "' via marker "
                                + application.markerQName()
                                + "), so the scope of the key is ambiguous;"
                                + " let one of them produce a plain type");
            }
            scopeProducer = application;
        }
        return new IdempotentRoute(
                required,
                keep,
                requestFingerprint,
                scopeProducer == null ? null : scopeProducer.markerQName());
    }

    /**
     * The longest keep in milliseconds the store accepts (WEB-IDEMPOTENCY-EXECUTE-8): {@code Long.MAX_VALUE
     * / 1000}. Mirrored here because this module never depends on the store.
     */
    private static final long MAX_KEEP_MILLIS = Long.MAX_VALUE / 1000;

    /** The last instant a PostgreSQL {@code timestamptz} holds, as the store checks it. */
    private static final Instant TIMESTAMPTZ_MAX =
            LocalDate.of(294276, 12, 31).atStartOfDay(ZoneOffset.UTC).toInstant();

    @NotNull
    private static Duration parseKeep(@NotNull String site, @NotNull String keepText) {
        String why;
        try {
            Duration keep = Duration.parse(keepText);
            long millis = keep.toMillis();
            if (millis < 1) {
                why = "it must be at least one millisecond";
            } else if (millis > MAX_KEEP_MILLIS
                    || Instant.now().plusMillis(millis).isAfter(TIMESTAMPTZ_MAX)) {
                why = "it is longer than the store can represent";
            } else {
                return keep;
            }
        } catch (DateTimeParseException e) {
            why =
                    "it is not an ISO-8601 duration in days, hours, minutes and seconds (like PT24H or P365D)";
        } catch (ArithmeticException | DateTimeException e) {
            why = "it is longer than the store can represent";
        }
        throw new RouteTableException(
                site + ": the @Idempotent keep '" + keepText + "' is invalid: " + why);
    }

    /**
     * Whether {@code qName} is {@code ancestorQName} or has it among its superclasses and super-interfaces,
     * read structurally through {@code resolver} and never by reflection. An unresolvable type reaches
     * nothing further ("contributes nothing", WEB-HANDLER-ROUTETABLE-3).
     */
    private static boolean implementsInterface(
            @NotNull String qName,
            @NotNull String ancestorQName,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> visited) {
        if (ancestorQName.equals(qName)) {
            return true;
        }
        if (OBJECT.equals(qName) || !visited.add(qName)) {
            return false;
        }
        KekropClass<?> clazz = resolver.apply(qName);
        List<KekropComplexType> parents = new ArrayList<>();
        if (clazz instanceof KekropPlainClass plain) {
            if (plain.getSuperClassType() != null) {
                parents.add(plain.getSuperClassType());
            }
            plain.getInterfaceList().forEach(parents::add);
        } else if (clazz instanceof KekropRecord record) {
            record.getInterfaceList().forEach(parents::add);
        } else if (clazz instanceof KekropEnum enumClass) {
            enumClass.getInterfaceList().forEach(parents::add);
        } else if (clazz instanceof KekropInterface iface) {
            iface.getInterfaceList().forEach(parents::add);
        }
        for (KekropComplexType parent : parents) {
            if (implementsInterface(parent.getName(), ancestorQName, resolver, visited)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String findBodyTypeName(@NotNull List<RouteParameter> parameters) {
        for (RouteParameter parameter : parameters) {
            if (parameter.source() == ParameterSource.BODY) {
                return parameter.javaTypeName();
            }
        }
        return null;
    }

    /**
     * Walks {@code qName}'s own class, then its superclass chain, for the first {@code @StatusCode}
     * (the build-time concern per {@code StatusCode}'s own javadoc: "@StatusCode is not
     * {@code @Inherited} ... whether kekrop-web-handler also walks a thrown class's own superclass chain to
     * resolve one"). Returns {@code null} when unresolvable (outside the classes this builder was
     * given) or when no ancestor up to {@code java.lang.Object} carries one — either way the route
     * still reaches {@code 500} unconditionally (see {@link #resolveFailureCodes}).
     *
     * <p>Package-private ({@code DispatcherGenerator}) — reused, not re-derived: the
     * generated dispatcher's own exception-to-status mapping must resolve a declared throwable's status
     * through the SAME walk this build-time check already runs, never a second copy that could silently
     * drift.
     */
    @Nullable
    static Integer resolveStatusCode(
            @NotNull String qName,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> visited) {
        if (OBJECT.equals(qName) || !visited.add(qName)) {
            return null;
        }
        KekropClass<?> clazz = resolver.apply(qName);
        if (clazz == null) {
            return null;
        }
        KekropAnnotation statusCode = findAnnotation(clazz.getAnnotationMap(), STATUS_CODE);
        if (statusCode != null) {
            return readIntParam(statusCode, 500);
        }
        if (clazz instanceof KekropPlainClass plain) {
            // plain is never java.lang.Object here (the OBJECT.equals(qName) guard above already
            // returned for that case) — but its OWN superclass can still be Object:
            // KekropPlainClass
            // carries a null superClassType both for Object itself AND for any class whose
            // superclass
            // IS Object (the model's own "implicit Object" encoding, ClassModelVisitor#buildPlain/
            // ClassEmitter#emit — never an engine defect). java.lang.Throwable is exactly
            // this case: its own superclass is Object, so a null superType here means the walk has
            // reached the JDK boundary one level early and must stop cleanly, the same as the
            // explicit
            // OBJECT.equals(qName) guard above.
            KekropComplexType superType = plain.getSuperClassType();
            return superType == null
                    ? null
                    : resolveStatusCode(superType.getName(), resolver, visited);
        }
        return null;
    }

    /**
     * Walks {@code qName}'s own class, then its superclass chain, for the first {@code @ErrorCode}
     * — the SAME walk {@link #resolveStatusCode} already runs, closest
     * annotation in the chain wins, never a second, independently-resolved copy. Validates the found
     * value's format ({@code [A-Z][A-Z0-9_]*}) the instant it is resolved — a build ERROR naming the
     * declaring class on a mismatch (the "Build-time validation" — an invalid
     * {@code @ErrorCode} value fails the build regardless of which caller happened to trigger this walk).
     * Returns {@code null} when unresolvable (outside the classes this builder was given) or when no
     * ancestor up to {@code java.lang.Object} carries one — the caller falls back to {@link
     * #statusDerivedErrorCode} in that case, exactly as {@link #resolveStatusCode}'s own callers fall
     * back to the universal {@code 500}.
     *
     * <p>Package-private ({@code DispatcherGenerator}, {@code SocketDispatcherGenerator}) —
     * reused, not re-derived: the generated dispatchers' own exception-to-code mapping must resolve a
     * declared throwable's code through the SAME walk this build-time check already runs.
     */
    @Nullable
    static String resolveErrorCode(
            @NotNull String qName,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> visited) {
        if (OBJECT.equals(qName) || !visited.add(qName)) {
            return null;
        }
        KekropClass<?> clazz = resolver.apply(qName);
        if (clazz == null) {
            return null;
        }
        KekropAnnotation errorCode = findAnnotation(clazz.getAnnotationMap(), ERROR_CODE);
        if (errorCode != null) {
            String value = readStringParam(errorCode, "value", "");
            if (!ERROR_CODE_PATTERN.matcher(value).matches()) {
                throw new RouteTableException(
                        "class "
                                + qName
                                + ": @ErrorCode(\""
                                + value
                                + "\") does not"
                                + " match "
                                + ERROR_CODE_PATTERN.pattern()
                                + " (UPPER_SNAKE)");
            }
            return value;
        }
        if (clazz instanceof KekropPlainClass plain) {
            // See #resolveStatusCode's identical handling: a null superType here means
            // qName's own superclass IS Object (KekropPlainClass's "implicit Object" encoding), not
            // that qName itself is unresolvable — the walk has reached the JDK boundary and must
            // stop
            // cleanly rather than dereference a superclass that was never recorded in the first
            // place.
            KekropComplexType superType = plain.getSuperClassType();
            return superType == null
                    ? null
                    : resolveErrorCode(superType.getName(), resolver, visited);
        }
        return null;
    }

    /**
     * The status-derived {@code @ErrorCode} fallback of WEB-HANDLER-ERRORCODES-3, applied when
     * {@link #resolveErrorCode} finds no {@code @ErrorCode} in a thrown class's hierarchy.
     *
     * <p>Package-private ({@code DispatcherGenerator}, {@code SocketDispatcherGenerator}) —
     * reused, not re-derived.
     */
    @NotNull
    static String statusDerivedErrorCode(int status) {
        if (status >= 500 && status <= 599) {
            return "INTERNAL_ERROR";
        }
        String phrase = STATUS_REASON_CODES.get(status);
        return phrase != null ? phrase : "HTTP_" + status;
    }

    /**
     * True iff {@code qName}'s own class, or some class up its superclass chain, IS {@code
     * ancestorQName} — a plain reachability test generalizing {@link #resolveStatusCode}/{@link
     * #resolveErrorCode}'s own superclass walk, rather than looking for a particular annotation. The one
     * caller this exists for: a declared exception recognized via its own {@code @StatusCode}/
     * {@code @ErrorCode} need NOT extend {@code org.kekrop.web.KekropWebException} at all (only that annotation
     * is required — a fixture proves exactly this, a plain {@code RuntimeException} carrying only
     * {@code @StatusCode}), yet {@code KekropWebException} is the one type across this framework that
     * structurally declares {@code errors()}; a generator about to emit a call to it must check this
     * first, never assume it holds and let the generated bytecode fail the JVM verifier instead.
     * {@code false} when {@code qName} is unresolvable, or when the chain reaches {@code java.lang.Object}
     * (or an unresolvable ancestor) without ever matching — the identical "an unresolvable reference
     * contributes nothing further, never a guess" reading this module already applies elsewhere
     * (WEB-HANDLER-ROUTETABLE-3).
     *
     * <p>Package-private ({@code DispatcherGenerator}, {@code SocketDispatcherGenerator}) —
     * reused, not re-derived.
     */
    static boolean isSubtypeOf(
            @NotNull String qName,
            @NotNull String ancestorQName,
            @NotNull Function<String, KekropClass<?>> resolver) {
        return isSubtypeOf(qName, ancestorQName, resolver, new HashSet<>());
    }

    private static boolean isSubtypeOf(
            @NotNull String qName,
            @NotNull String ancestorQName,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> visited) {
        if (ancestorQName.equals(qName)) {
            return true;
        }
        if (OBJECT.equals(qName) || !visited.add(qName)) {
            return false;
        }
        KekropClass<?> clazz = resolver.apply(qName);
        if (!(clazz instanceof KekropPlainClass plain)) {
            return false;
        }
        // A null superType means qName's own superclass IS Object (see
        // #resolveStatusCode's identical handling) — the walk has reached the JDK boundary with no
        // match, never a defect to dereference through.
        KekropComplexType superType = plain.getSuperClassType();
        return superType != null
                && isSubtypeOf(superType.getName(), ancestorQName, resolver, visited);
    }

    // === Build WARNING: a root-level template segment ====================================

    /**
     * Build WARNING (the deliverable list, restated in — "a
     * template occupies a whole segment"): a route with no class-level {@code @Route} prefix whose
     * whole path is a single {@code {template}} segment matches exactly one path segment, even though
     * it visually reads as if it might match more. This is visibility, not prohibition — the
     * concrete-beats-template rule already protects every declared concrete route from being shadowed,
     * so the build only warns, it never fails.
     * <p>
     * Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived.
     */
    static void logWarningIfRootLevelTemplate(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull HttpVerb verb,
            @NotNull String routePrefix,
            @NotNull String path,
            @NotNull EngineLog log) {
        if (!stripSlashes(routePrefix).isEmpty()) {
            return;
        }
        List<String> segments = new ArrayList<>();
        for (String segment : path.split("/")) {
            if (!segment.isEmpty()) {
                segments.add(segment);
            }
        }
        if (segments.size() != 1) {
            return;
        }
        String onlySegment = segments.getFirst();
        if (onlySegment.startsWith("{") && onlySegment.endsWith("}")) {
            log.warn(
                    "route "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "() ("
                            + verb
                            + " "
                            + path
                            + "): a root-level template segment with no class-level @Route prefix matches"
                            + " exactly one path segment — it looks like it might match more, but it does not");
        }
    }

    // === Build WARNING: @Body on GET/HEAD
    // ============================================================

    /** Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived. */
    static void logWarningIfBodyOnGetOrHead(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull HttpVerb verb,
            @NotNull List<RouteParameter> parameters,
            @NotNull EngineLog log) {
        if (!verb.warnsOnBody()) {
            return;
        }
        for (RouteParameter parameter : parameters) {
            if (parameter.source() == ParameterSource.BODY) {
                log.warn(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "() ("
                                + verb
                                + "): @Body has no defined semantics on "
                                + verb
                                + " — the spec gives it no"
                                + " meaning, a proxy may strip it, and a browser's fetch() cannot send one");
                return;
            }
        }
    }

    // === Build ERROR: duplicate path+verb
    // ============================================================

    // Package-private: RunRoutes runs this same rule over the routes a live engine run gathered.
    static void checkDuplicates(@NotNull List<RouteEntry> entries) {
        Map<String, RouteEntry> seen = new TreeMap<>();
        for (RouteEntry entry : entries) {
            String key = entry.duplicateKey();
            RouteEntry existing = seen.get(key);
            if (existing != null) {
                throw new RouteTableException(
                        "duplicate route "
                                + entry.verb()
                                + " "
                                + entry.path()
                                + ": declared by both "
                                + existing.declaringClass()
                                + "#"
                                + existing.declaringMethod()
                                + "() and "
                                + entry.declaringClass()
                                + "#"
                                + entry.declaringMethod()
                                + "()");
            }
            seen.put(key, entry);
        }
    }

    // === bodyless-verb @Body ERROR (checked while binding parameters, needs the verb — folded in
    // here
    // rather than in buildParameters, which does not see the verb)
    // ===================================

    /**
     * Build ERROR: "@Body on a body-less verb (GET/HEAD/DELETE/OPTIONS) without @Nullable". Checked
     * once per (method, verb-occurrence) pair, since @Body binds the METHOD while body-lessness is a
     * property of the VERB — a method aliased under both a body-less and a body-carrying verb is
     * legal for the body-carrying alias and rejected only for the body-less one.
     * <p>
     * Package-private ({@code OpenApiFragmentGenerator}) — reused, not re-derived.
     */
    static void checkBodyOnBodylessVerb(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull HttpVerb verb,
            @NotNull List<RouteParameter> parameters) {
        if (!verb.isBodyLess()) {
            return;
        }
        for (RouteParameter parameter : parameters) {
            if (parameter.source() == ParameterSource.BODY && !parameter.nullable()) {
                throw new RouteTableException(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "() ("
                                + verb
                                + "): @Body parameter '"
                                + parameter.key()
                                + "' is not allowed on"
                                + " a body-less verb without @Nullable");
            }
        }
    }

    // === interceptors =====================================================================

    /**
     * One resolved interceptor invocation applicable to a route: the marker annotation that triggered it,
     * the interceptor implementation itself, its own {@code before(...)} method (discovered structurally
     * — {@code Interceptor} declares none, {@code Interceptor}'s own javadoc), the produced type read off
     * the interceptor's {@code Interceptor<T>} generic signature ({@code null} for a raw implementation,
     * which never happens for a well-formed one but is never guessed), and the raw, unresolved
     * {@code @Intercepts#after()} marker names this application's own ordering depends on.
     *
     * <p>The declared {@code throws} types of {@code beforeMethod} are part of the route's answerable
     * types ({@link #declaredThrowableQNames}).
     */
    record InterceptorApplication(
            @NotNull String markerQName,
            @NotNull KekropPlainClass interceptorClass,
            @NotNull KekropPlainMethod beforeMethod,
            @Nullable String producedTypeName,
            @NotNull List<String> afterMarkerQNames) {}

    /**
     * The first annotation on {@code map} whose OWN declaration structurally carries {@code @Intercepts}
     * — the same resolver-based read the marker/interceptor binding itself already uses
     * ({@link #readInterceptsAnnotation}), never a deny-list of the framework's own other parameter
     * annotations (review: a deny-list is open-world-unsafe — this project's own mandatory
     * {@code @NotNull} on parameters, {@code AGENTS.md} Part 2 §1, is exactly the annotation such a list
     * would have missed, and every future parameter annotation this framework ever adds would be another
     * silent trap). {@code null} when no annotation present resolves to an interceptor marker, in which
     * case the parameter's own declared type is resolved as a group interface instead
     * ({@link #resolveGroupParameter}) — whose own "cannot be determined" error already names
     * {@code @Intercepts} as a possible cause for a consumer who forgot to declare it on their own marker.
     * <p>
     * Package-private ({@code DispatcherGenerator}) — reused at generation time to find, for a given
     * controller parameter, which already-resolved {@link InterceptorApplication} it is bound to.
     */
    @Nullable
    static KekropAnnotation findInterceptorMarkerAnnotation(
            @NotNull ReadOnlyKekropAnnotationMap map,
            @NotNull Function<String, KekropClass<?>> resolver) {
        for (KekropComplexType type : map.keySet()) {
            String qName = type.getName();
            if (readInterceptsAnnotation(qName, resolver) != null) {
                return map.get(type);
            }
        }
        return null;
    }

    /**
     * Build ERROR: "a type mismatch between the parameter and the interceptor's produced type", naming
     * both. {@code markerAnnotation}'s own declaration is already known to carry {@code @Intercepts} — the
     * caller ({@link #findInterceptorMarkerAnnotation}) only ever hands this method a marker that already
     * resolved that way — so there is no "no @Intercepts" case left to reject here; that consumer mistake
     * (a marker annotation with no {@code @Intercepts}) is no longer distinguishable from "not a marker at
     * all" and falls to {@link #resolveGroupParameter}'s own build ERROR instead.
     */
    @NotNull
    private static RouteParameter bindInterceptorParameter(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull KekropMethodParameter parameter,
            @NotNull KekropAnnotation markerAnnotation,
            @NotNull Function<String, KekropClass<?>> resolver) {
        String markerQName = markerAnnotation.getType().getName();
        String site = "route " + controller.getQName() + "#" + method.getName() + "()";
        KekropAnnotation intercepts =
                Objects.requireNonNull(
                        readInterceptsAnnotation(markerQName, resolver),
                        "findInterceptorMarkerAnnotation only ever returns a marker whose own declaration already"
                                + " carries @Intercepts");
        InterceptorApplication application =
                buildInterceptorApplication(markerQName, intercepts, resolver, site);
        String producedTypeName = application.producedTypeName();
        String paramTypeName = parameter.getType().getName();
        if (producedTypeName == null || !producedTypeName.equals(paramTypeName)) {
            throw new RouteTableException(
                    site
                            + ": parameter '"
                            + parameter.getName()
                            + "' has type '"
                            + paramTypeName
                            + "', but interceptor '"
                            + application.interceptorClass().getQName()
                            + "' (serving @"
                            + markerQName
                            + ") produces '"
                            + (producedTypeName == null ? "<unresolvable>" : producedTypeName)
                            + "' — the parameter's own type must match the interceptor's produced type exactly");
        }
        return new RouteParameter(
                ParameterSource.INTERCEPTOR,
                markerQName,
                paramTypeName,
                false,
                false,
                null,
                null,
                null,
                application.interceptorClass().getQName());
    }

    /**
     * The HTTP half's own "route ..." error-message site prefix for one (controller, method) pair — the
     * exact text {@link #resolveInterceptors} used to compute internally before made {@code
     * site} an explicit argument (so the socket half could supply its own, differently-shaped text
     * instead). Package-private ({@code DispatcherGenerator}) — the one place this HTTP-specific text is
     * assembled, so both this class's own {@link #build} and {@code DispatcherGenerator} pass byte-for-byte
     * the same string {@code resolveInterceptors} always used to derive on its own.
     */
    @NotNull
    static String routeSite(
            @NotNull KekropPlainClass controller, @NotNull KekropPlainMethod method) {
        return "route " + controller.getQName() + "#" + method.getName() + "()";
    }

    /**
     * Every interceptor application this route (one controller method, already-bound {@code parameters}
     * included) needs, gathered from class-level, method-level and parameter-level marker annotations
     * ("runs at most once per request however many places its own marker annotation appears"
     * — merged by marker qName, never invoked twice for the same marker), then ordered by
     * {@code @Intercepts#after()} — build ERROR on a cycle. Reused, not re-derived: {@link RouteTableBuilder#build}
     * calls this per route for its own validation-only effect (a cycle/mismatch is a build ERROR
     * regardless of whether any live dispatch ever runs), and {@code DispatcherGenerator} calls
     * it again for the SAME route to get the live, generation-ready ordering — never a second, independently
     * re-derived scan.
     *
     * @param site       the error-message site prefix this call's own failures are reported under —
     * the HTTP half passes {@link #routeSite}'s own "route ..." text; the
     *                   socket half ({@code SocketDispatcherGenerator}) passes its own "socket ..." text,
     *                   so a build error this call itself raises (an unresolvable marker) never reads
     *                   HTTP-shaped from a socket-class dispatch
     * @param parameters the ALREADY-BUILT parameter list for this exact (controller, method) pair (see
     *                   {@link #buildParameters}) — its {@link ParameterSource#INTERCEPTOR} entries are
     *                   reused directly rather than re-scanned from the method's own parameters a second time
     */
    @NotNull
    static List<InterceptorApplication> resolveInterceptors(
            @NotNull String site,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull List<RouteParameter> parameters,
            @NotNull Function<String, KekropClass<?>> resolver) {
        Map<String, InterceptorApplication> byMarker = new LinkedHashMap<>();
        collectClassOrMethodMarkers(
                controller.getAnnotationMap(), CLASS_LEVEL_NON_MARKER, resolver, site, byMarker);
        collectClassOrMethodMarkers(
                method.getAnnotationMap(), METHOD_LEVEL_NON_MARKER, resolver, site, byMarker);
        for (RouteParameter parameter : parameters) {
            if (parameter.source() == ParameterSource.INTERCEPTOR) {
                byMarker.computeIfAbsent(
                        parameter.key(),
                        markerQName -> {
                            KekropAnnotation intercepts =
                                    readInterceptsAnnotation(markerQName, resolver);
                            // Already validated once, in bindInterceptorParameter, at the moment
                            // this exact
                            // RouteParameter was built — re-resolving here (cheap: one Context/map
                            // lookup, no
                            // classloading) keeps buildInterceptorApplication the ONE place an
                            // InterceptorApplication
                            // is ever built, rather than a second copy that could silently drift.
                            return buildInterceptorApplication(
                                    markerQName,
                                    Objects.requireNonNull(
                                            intercepts, "already validated non-null"),
                                    resolver,
                                    site);
                        });
            }
        }
        return orderInterceptors(site, new ArrayList<>(byMarker.values()));
    }

    /**
     * Scans {@code map}'s own annotations for one carrying {@code @Intercepts} on its declaration, adding
     * each one found to {@code byMarker} (skipping {@code excluded} — this builder's own already-recognized
     * annotations at this placement, purely as an optimization, and a marker already present). An
     * annotation here that carries no {@code @Intercepts} is simply not an interceptor usage — never a
     * build ERROR (see {@link #CLASS_LEVEL_NON_MARKER}'s own javadoc for why), the identical reading
     * {@link #findInterceptorMarkerAnnotation} already applies at the parameter placement.
     */
    private static void collectClassOrMethodMarkers(
            @NotNull ReadOnlyKekropAnnotationMap map,
            @NotNull Set<String> excluded,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull String site,
            @NotNull Map<String, InterceptorApplication> byMarker) {
        for (KekropComplexType type : map.keySet()) {
            String qName = type.getName();
            if (excluded.contains(qName) || byMarker.containsKey(qName)) {
                continue;
            }
            KekropAnnotation intercepts = readInterceptsAnnotation(qName, resolver);
            if (intercepts != null) {
                byMarker.put(qName, buildInterceptorApplication(qName, intercepts, resolver, site));
            }
        }
    }

    /**
     * The {@code @Intercepts} annotation carried by {@code markerQName}'s OWN declaration, or {@code null}
     * when {@code markerQName} does not resolve to an annotation type at all, or resolves but carries no
     * {@code @Intercepts} — either way, "no interceptor found for this marker".
     */
    @Nullable
    private static KekropAnnotation readInterceptsAnnotation(
            @NotNull String markerQName, @NotNull Function<String, KekropClass<?>> resolver) {
        KekropClass<?> declaration = resolver.apply(markerQName);
        if (!(declaration instanceof KekropAnnotationClass annotationClass)) {
            return null;
        }
        return findAnnotation(annotationClass.getAnnotationMap(), INTERCEPTS);
    }

    /**
     * Resolves a marker's own {@code @Intercepts} into a full {@link InterceptorApplication} — the
     * interceptor class, its structurally-discovered {@code before(...)} method, and its produced type.
     * Once {@code intercepts} is known to exist (the caller's own job), every failure here is a genuine
     * build ERROR regardless of placement: the consumer explicitly named an interceptor that cannot
     * actually be used.
     */
    @NotNull
    private static InterceptorApplication buildInterceptorApplication(
            @NotNull String markerQName,
            @NotNull KekropAnnotation intercepts,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull String site) {
        KekropAnnotationParameter valueParam = intercepts.getValues().get("value");
        if (valueParam == null) {
            throw new RouteTableException(
                    site
                            + ": @Intercepts on "
                            + markerQName
                            + " declares no interceptor"
                            + " ('value' is missing)");
        }
        String interceptorQName = valueParam.getTypeValue().getName();
        KekropClass<?> interceptorDecl = resolver.apply(interceptorQName);
        if (!(interceptorDecl instanceof KekropPlainClass interceptorClass)) {
            throw new RouteTableException(
                    site
                            + ": @Intercepts on "
                            + markerQName
                            + " names '"
                            + interceptorQName
                            + "', which cannot be resolved as a concrete Interceptor implementation");
        }
        KekropPlainMethod beforeMethod = findBeforeMethod(interceptorClass);
        if (beforeMethod == null) {
            throw new RouteTableException(
                    site
                            + ": interceptor '"
                            + interceptorQName
                            + "' (serving @"
                            + markerQName
                            + ") must declare exactly one method named '"
                            + BEFORE_METHOD_NAME
                            + "'");
        }
        String producedTypeName = producedTypeOf(interceptorClass);
        List<String> after = new ArrayList<>();
        KekropAnnotationParameter afterParam = intercepts.getValues().get("after");
        if (afterParam != null) {
            for (Object value : afterParam.getValues()) {
                if (value instanceof KekropType afterType) {
                    after.add(afterType.getName());
                }
            }
        }
        return new InterceptorApplication(
                markerQName, interceptorClass, beforeMethod, producedTypeName, after);
    }

    /**
     * {@code interceptorClass}'s own declared method named {@code before}, or {@code null} when it
     * declares none or more than one — {@code Interceptor} itself declares no such method for the reason
     * {@code Interceptor}'s own javadoc gives (a fixed interface method cannot express a per-implementor
     * parameter list), so this builder discovers it structurally instead.
     */
    @Nullable
    private static KekropPlainMethod findBeforeMethod(@NotNull KekropPlainClass interceptorClass) {
        KekropPlainMethod found = null;
        for (KekropPlainMethod candidate : interceptorClass.getDeclaredMethods()) {
            if (BEFORE_METHOD_NAME.equals(candidate.getName())) {
                if (found != null) {
                    return null;
                }
                found = candidate;
            }
        }
        return found;
    }

    /**
     * The produced type {@code T}, read off {@code interceptorClass}'s own {@code Interceptor<T>} generic
     * signature ({@code Interceptor}'s own javadoc: "the one build-time fact still readable directly off
     * {@code Interceptor<T>} itself") — {@code null} when {@code interceptorClass} does not implement
     * {@code Interceptor} at all, or implements it raw (no type argument).
     */
    @Nullable
    private static String producedTypeOf(@NotNull KekropPlainClass interceptorClass) {
        for (KekropComplexType interfaceType : interceptorClass.getInterfaceList()) {
            if (INTERCEPTOR.equals(interfaceType.getName())) {
                if (interfaceType.getArgumentList().isEmpty()) {
                    return null;
                }
                return interfaceType.getArgumentList().getFirst().getType().getName();
            }
        }
        return null;
    }

    /**
     * Orders {@code apps} by {@code @Intercepts#after()} (Kahn's algorithm: repeatedly take an application
     * with no remaining unresolved dependency, in the order it first becomes ready, breaking ties by
     * {@code apps}'s own input order). An {@code after()} entry naming no marker actually present in
     * {@code apps} is vacuously satisfied ({@code Intercepts#after()}'s own javadoc) — never a dependency.
     * Build ERROR: "a cycle in the declared ordering" when the graph cannot be fully ordered.
     *
     * <p>Package-private ({@code SocketDispatcherGenerator}) — the socket half calls this
     * directly, over its OWN merged, whole-class connect-time interceptor set (never a per-route subset),
     * with its own "socket ..." {@code site} text, so a cycle it finds never reads HTTP-shaped.
     */
    @NotNull
    static List<InterceptorApplication> orderInterceptors(
            @NotNull String site, @NotNull List<InterceptorApplication> apps) {
        if (apps.size() <= 1) {
            return apps;
        }
        Map<String, InterceptorApplication> byMarker = new LinkedHashMap<>();
        for (InterceptorApplication app : apps) {
            byMarker.put(app.markerQName(), app);
        }
        Map<String, List<String>> dependents = new LinkedHashMap<>();
        Map<String, Integer> remaining = new LinkedHashMap<>();
        for (InterceptorApplication app : apps) {
            int deps = 0;
            for (String after : app.afterMarkerQNames()) {
                if (byMarker.containsKey(after)) {
                    dependents
                            .computeIfAbsent(after, key -> new ArrayList<>())
                            .add(app.markerQName());
                    deps++;
                }
            }
            remaining.put(app.markerQName(), deps);
        }
        List<String> ready = new ArrayList<>();
        for (InterceptorApplication app : apps) {
            if (remaining.get(app.markerQName()) == 0) {
                ready.add(app.markerQName());
            }
        }
        List<InterceptorApplication> ordered = new ArrayList<>();
        int cursor = 0;
        while (cursor < ready.size()) {
            String marker = ready.get(cursor++);
            ordered.add(byMarker.get(marker));
            for (String dependent : dependents.getOrDefault(marker, List.of())) {
                int left = remaining.merge(dependent, -1, Integer::sum);
                if (left == 0) {
                    ready.add(dependent);
                }
            }
        }
        if (ordered.size() != apps.size()) {
            Set<String> stuck = new TreeSet<>(byMarker.keySet());
            for (InterceptorApplication done : ordered) {
                stuck.remove(done.markerQName());
            }
            throw new RouteTableException(
                    site
                            + ": a cycle exists in the declared interceptor ordering among "
                            + stuck
                            + " (@Intercepts#after())");
        }
        return ordered;
    }

    // === annotation-map helpers
    // =======================================================================

    private static boolean hasAnnotationNamed(
            @NotNull ReadOnlyKekropAnnotationMap map, @NotNull String qName) {
        return findAnnotation(map, qName) != null;
    }

    @Nullable
    private static KekropAnnotation findAnnotation(
            @NotNull ReadOnlyKekropAnnotationMap map, @NotNull String qName) {
        for (KekropComplexType type : map.keySet()) {
            if (type.getName().equals(qName)) {
                return map.get(type);
            }
        }
        return null;
    }

    @NotNull
    private static String readStringParam(
            @NotNull KekropAnnotation annotation,
            @NotNull String key,
            @NotNull String defaultValue) {
        KekropAnnotationParameter param = annotation.getValues().get(key);
        if (param == null) {
            return defaultValue;
        }
        Object value = param.getValue();
        return value instanceof String s ? s : defaultValue;
    }

    private static int readIntParam(@NotNull KekropAnnotation annotation, int defaultValue) {
        KekropAnnotationParameter param = annotation.getValues().get("value");
        if (param == null) {
            return defaultValue;
        }
        Object value = param.getValue();
        return value instanceof Integer i ? i : defaultValue;
    }

    @SuppressWarnings("SameParameterValue") // mirrors readStringParam/readIntParam above, a general
    // annotation-value parsing helper whose only current caller happens to pass one default
    private static long readLongParam(@NotNull KekropAnnotation annotation, long defaultValue) {
        KekropAnnotationParameter param = annotation.getValues().get("value");
        if (param == null) {
            return defaultValue;
        }
        Object value = param.getValue();
        return value instanceof Long l ? l : defaultValue;
    }

    private static boolean isEnum(
            @NotNull KekropType type, @NotNull Function<String, KekropClass<?>> resolver) {
        KekropClass<?> resolved = resolver.apply(type.getName());
        return resolved instanceof KekropEnum;
    }
}

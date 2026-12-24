package org.kekrop.web.handler.route;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * Turns one controller's routes for ONE HTTP verb into an OpenAPI fragment
 * (WEB-HANDLER-OPENAPI-1) — one file per (controller &times; verb), never one
 * document for the whole application; see WEB-DOC-11 for why that shape was
 * chosen. Called once per live dispatch by each of the seven thin per-verb {@link
 * org.kekrop.engine.Handler} implementations in this package ({@code GetDispatcherHandler}, ...,
 * {@code HeadDispatcherHandler}), right after {@link DispatcherGenerator#generate}. Each verb's
 * single owner calls both shared generators in turn, because the engine's "one annotation, one
 * handler" rule forbids a second live {@code Handler} claiming the same verb annotation.
 *
 * <p><b>Everything structural is derived; only {@code @Doc}/{@code @Example} prose and the
 * {@code @ResponseHeader} and {@code @DownloadType} declarations are read verbatim.</b> Path, verb, parameter
 * source/type/optionality, the request/response schema, the success code and every reachable failure
 * code (including {@code 408} for a body-taking route) are all derived from {@link RouteTableBuilder}'s
 * own validated model — reused here, never re-implemented, via the resolver-taking overloads {@link
 * RouteTableBuilder} exposes for exactly this purpose. A {@code @ResponseHeader} (WEB-HANDLER-OPENAPI-13
 * to -18) is the one input that cannot be derived, because a header is set imperatively at runtime; it is
 * validated here and a bad or misplaced declaration fails the build with a {@link RouteTableException}.
 *
 * <p><b>Class resolution is on-demand, through {@link Context#neighbor(String)}</b> — this generator
 * has no preloaded {@code Collection<KekropClass<?>>} the way {@link RouteTableBuilder#build} does
 * (a live per-class {@code Handler} dispatch never sees the whole application's classes at once); an
 * unresolvable reference is treated exactly like {@link RouteTableBuilder}'s own WEB-HANDLER-ROUTETABLE-3 rule — it
 * either fails the check that needed it, or contributes nothing further, never a silent guess.
 */
final class OpenApiFragmentGenerator {

    private static final String RESOURCE_PREFIX = "META-INF/kekrop/openapi/";

    private static final String EXAMPLE = "org.kekrop.web.Example";
    private static final String RESPONSE_HEADER = "org.kekrop.web.ResponseHeader";
    private static final String RESPONSE_HEADERS = "org.kekrop.web.ResponseHeaders";
    private static final String RESPONSE = "org.kekrop.web.Response";
    private static final String BODY = "org.kekrop.web.Body";
    static final String UPLOADED_FILE = "org.kekrop.web.UploadedFile";
    private static final String LIST = "java.util.List";

    /** RFC 7807-lite, widened additively to five members ({@code WEB-CORE-PROBLEM-5}):
     * {@code status}/{@code title}/{@code detail} plus {@code code} (always present) and {@code
     * errors} — {@code kekrop-web-handler} does not depend on {@code kekrop-web-core}'s
     * {@code ProblemDetails}, so its shape is read structurally from that module's own doc, not from a
     * compile dependency. */
    private static final List<String> PROBLEM_DETAILS_FIELDS = List.of("status", "title", "detail");

    /** {@code errors[].code}/{@code errors[].field} ({@code {code, field?}}) —
     * a violation's own {@code code} carries no derivable enum (an application's own business-rule
     * codes, never mechanically enumerable the way a response-level {@code code} is), so it is always a
     * plain string, exactly like {@code field} — plus the two members added, {@code in} and
     * {@code allowed}. */
    private static final List<String> VIOLATION_FIELDS = List.of("code", "field", "in", "allowed");

    /** RFC 7230 section 3.2.6 {@code token}; the grammar {@code KekropWebException#header} enforces on a name. */
    private static final Pattern HEADER_NAME_PATTERN =
            Pattern.compile("[!#$%&'*+\\-.^_`|~0-9A-Za-z]+");

    private OpenApiFragmentGenerator() {}

    /**
     * Builds the OpenAPI fragment for every route {@code ctx.currentClass()} declares under
     * {@code verb}, and registers it via {@link Context#registerResource(String, byte[])} — one call,
     * once this verb's whole content for this controller is known, per {@code registerResource}'s own
     * accumulate-then-register-once contract.
     *
     * @param ctx  the mediator for the class currently being handled, never {@code null}
     * @param verb the HTTP verb this dispatch's own {@code Handler} owns, never {@code null}
     * @throws RouteTableException if a route violates a build rule of {@link RouteTableBuilder} or of the
     *                             OpenAPI naming rule, for example an {@code @Idempotent} or
     *                             {@code @DownloadType} on a method without a verb annotation, an
     *                             invalid {@code @DownloadType} or {@code @ResponseHeader}, two DTO
     *                             schemas that collide on one name, or a generic DTO whose type arguments
     *                             grow without end
     */
    static void generate(@NotNull Context ctx, @NotNull HttpVerb verb) {
        Objects.requireNonNull(ctx, "ctx");
        Objects.requireNonNull(verb, "verb");

        KekropClass<?> current = ctx.currentClass();
        if (!(current instanceof KekropPlainClass controller)) {
            // Every verb annotation targets a METHOD (ElementType.METHOD); only a plain class ever
            // declares a plain method, so a non-plain class can never be a real controller
            // (RouteTableBuilder#build's own isController check draws the identical line).
            return;
        }

        Function<String, KekropClass<?>> resolver = qName -> resolveOrNull(ctx, qName);

        // A controller is never instantiated (static handler methods, WEB-HANDLER-ROUTETABLE-5).
        // The checks on static handlers and mutable static fields belong to DispatcherGenerator,
        // which emits the invocation; this generator only describes routes.
        String routePrefix = RouteTableBuilder.readRoutePrefix(controller);
        String tagName = simpleName(controller.getQName());
        String tagDoc = RouteTableBuilder.docTextOf(controller.getAnnotationMap());

        // Every distinct DTO schema this fragment's operations reach is emitted here once, keyed by
        // its own fully qualified class name — shared across every operation this one `generate`
        // call builds, so the same DTO used by two routes in this controller gets one definition,
        // and a self-referencing DTO is expressed by `$ref` rather than a cycle cut short.
        Map<String, Object> schemas = new LinkedHashMap<>();
        // the canonical (dto FQN + grounded type-argument FQNs) identity each `schemas` key was
        // actually generated from — shared across this same `generate` call, so a SECOND, genuinely
        // different parameterization that happens to generate the identical short name (the naming
        // rule) is caught as a build ERROR rather than silently overwriting the first one's
        // definition. A non-generic DTO's own key is its FQN, which is its own canonical identity
        // by construction, so this map is consulted uniformly for both cases (see dtoSchemaRef).
        Map<String, String> schemaOwners = new LinkedHashMap<>();
        Map<String, Object> paths = new LinkedHashMap<>();
        RunRoutes runRoutes = RunRoutes.of(ctx);
        checkNoMisplacedResponseHeaders(controller);
        RouteTableBuilder.checkIdempotentHasAVerb(controller);
        RouteTableBuilder.checkDownloadTypeOnlyOnRoutes(controller);
        for (KekropPlainMethod method : controller.getDeclaredMethods()) {
            for (String rawPath : RouteTableBuilder.verbOccurrences(method, verb)) {
                String path = RouteTableBuilder.joinPath(routePrefix, rawPath);
                RouteTableBuilder.logWarningIfRootLevelTemplate(
                        controller, method, verb, routePrefix, path, ctx.log());

                List<RouteParameter> parameters =
                        RouteTableBuilder.buildParameters(controller, method, resolver);
                RouteTableBuilder.checkBodyOnBodylessVerb(controller, method, verb, parameters);
                RouteTableBuilder.checkPathTemplateMatch(controller, method, path, parameters);
                RouteTableBuilder.logWarningIfBodyOnGetOrHead(
                        controller, method, verb, parameters, ctx.log());

                RouteTableBuilder.ReturnInfo returnInfo =
                        RouteTableBuilder.resolveReturnInfo(controller, method);
                int successCode = RouteTableBuilder.resolveSuccessCode(method, returnInfo);
                // The applied interceptors' declared throws join the route's own
                // (WEB-HANDLER-FAILURECODES-6); the SAME resolution RouteTableBuilder#build
                // validates, so the two cannot disagree.
                List<RouteTableBuilder.InterceptorApplication> interceptors =
                        RouteTableBuilder.resolveInterceptors(
                                RouteTableBuilder.routeSite(controller, method),
                                controller,
                                method,
                                parameters,
                                resolver);
                List<String> throwableQNames =
                        RouteTableBuilder.declaredThrowableQNames(method, interceptors);
                RouteTableBuilder.IdempotentRoute idempotent =
                        RouteTableBuilder.resolveIdempotent(
                                controller,
                                method,
                                verb,
                                parameters,
                                interceptors,
                                returnInfo,
                                resolver);
                SortedSet<Integer> failureCodes =
                        RouteTableBuilder.resolveFailureCodes(
                                method,
                                interceptors,
                                resolver,
                                parameters,
                                returnInfo.nullable(),
                                idempotent);
                // The refusals of a route returning Outcome add their statuses
                // (WEB-HANDLER-FAILURECODES-11); the set without them tells which statuses also
                // have the problem shape of a thrown type or of the framework
                // (WEB-HANDLER-OUTCOME-16).
                List<OutcomeSupport.Refusal> refusals =
                        OutcomeSupport.refusalsOf(
                                controller,
                                method,
                                parameters,
                                interceptors,
                                idempotent,
                                failureCodes,
                                resolver);
                SortedSet<Integer> problemStatuses = new TreeSet<>(failureCodes);
                failureCodes.addAll(OutcomeSupport.statusesOf(refusals));

                // Gathered run-scoped for the run-end duplicate check and table print.
                runRoutes.add(
                        new RouteEntry(
                                verb,
                                path,
                                controller.getQName(),
                                method.getName(),
                                parameters,
                                returnInfo.typeName(),
                                successCode,
                                failureCodes,
                                RouteTableBuilder.resolveMaxBodySizeBytes(
                                        controller, method, parameters, resolver)));

                Map<String, Object> operation;
                try {
                    operation =
                            buildOperation(
                                    controller,
                                    method,
                                    verb,
                                    path,
                                    tagName,
                                    parameters,
                                    returnInfo,
                                    successCode,
                                    failureCodes,
                                    problemStatuses,
                                    refusals,
                                    throwableQNames,
                                    idempotent,
                                    resolver,
                                    schemas,
                                    schemaOwners);
                } catch (GrowingTypeException e) {
                    throw e.at(RouteTableBuilder.routeSite(controller, method));
                }

                addOperation(paths, controller, method, verb, path, operation);
            }
        }

        if (paths.isEmpty()) {
            // The verb annotation was present (this handler was dispatched at all), but every
            // occurrence resolved to nothing — unreachable in practice with real compiled bytecode,
            // but never worth registering an empty fragment for.
            return;
        }

        Map<String, Object> fragment = new LinkedHashMap<>();
        fragment.put("paths", paths);
        // tagDoc is attached here, once, on the fragment's own top-level "tags" entry - never
        // repeated per operation inside buildOperation, which never receives it at all.
        if (tagDoc != null) {
            Map<String, Object> tag = new LinkedHashMap<>();
            tag.put("name", tagName);
            tag.put("description", tagDoc);
            fragment.put("tags", List.of(tag));
        }
        if (!schemas.isEmpty()) {
            // Every distinct DTO this fragment's operations reached is already keyed by its own
            // fully qualified class name — this is the fragment's own components.schemas section
            // FragmentMerger (kekrop-web-core) already unions by that same key.
            Map<String, Object> components = new LinkedHashMap<>();
            components.put("schemas", schemas);
            fragment.put("components", components);
        }

        ctx.registerResource(
                fragmentPath(controller.getQName(), verb), JsonWriter.toBytes(fragment));
    }

    /**
     * Adds {@code operation} under {@code path}'s own path-item object, keyed by {@code verb}'s
     * lowercase name — merging into an already-present path item when this controller's OWN method set
     * produced another verb-occurrence at the identical path (never possible for THIS verb, since a
     * single fragment covers exactly one verb; this defends against the same method being aliased twice
     * onto the identical path for the SAME verb, the "duplicate path+verb" ERROR scoped to
     * this one controller rather than the whole application — {@link RouteTableBuilder#build}'s own
     * cross-controller {@code checkDuplicates} runs at the end of each live run through
     * {@link RunRoutes#complete} (WEB-HANDLER-ROUTETABLE-15) and again in {@code build}).
     */
    private static void addOperation(
            @NotNull Map<String, Object> paths,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull HttpVerb verb,
            @NotNull String path,
            @NotNull Map<String, Object> operation) {
        String verbKey = verb.name().toLowerCase(Locale.ROOT);
        Object existing = paths.get(path);
        Map<String, Object> pathItem;
        if (existing instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> casted = (Map<String, Object>) map;
            pathItem = casted;
        } else {
            pathItem = new LinkedHashMap<>();
            paths.put(path, pathItem);
        }
        if (pathItem.containsKey(verbKey)) {
            throw new RouteTableException(
                    "duplicate route "
                            + verb
                            + " "
                            + path
                            + ": declared twice by "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "()");
        }
        pathItem.put(verbKey, operation);
    }

    /**
     * Builds one OpenAPI operation object for a route.
     *
     * @param controller     the controller class, for the operation id and the error sites
     * @param method         the route method
     * @param verb           the HTTP verb this operation is registered under
     * @param path           the full route path, route prefix included
     * @param tagName        the controller's simple name, the operation's tag
     * @param parameters     the route's resolved parameters, never {@code null}
     * @param returnInfo     the resolved return of the route, never {@code null}
     * @param successCode    the status of the success response
     * @param failureCodes   the route's failure-code set ({@link RouteTableBuilder#resolveFailureCodes}),
     *                       never {@code null}
     * @param problemStatuses the statuses that can be answered with a {@code ProblemDetails} body, see
     *                       {@link #buildResponses}; never {@code null}
     * @param refusals       the refusals of an {@code Outcome} return, never {@code null}, possibly empty
     * @param idempotent     the route's {@code @Idempotent} settings, {@code null} when it carries none
     * @param resolver       resolves a qualified type name to its model, {@code null} if unknown; never
     *                       {@code null} itself
     * @param throwableQNames the route's declared throwable types, the method's own plus its applied
     *                       interceptors' ({@link RouteTableBuilder#declaredThrowableQNames}), never
     *                       {@code null}; they decide the error codes and headers of the error responses
     * @param schemas        the fragment-wide DTO schemas, never {@code null}; extended in place
     * @param schemaOwners   the canonical identity behind each {@code schemas} key, never {@code null};
     *                       extended in place
     * @return a new mutable operation map, never {@code null}
     * @throws RouteTableException if a {@code @ResponseHeader} declaration is invalid (see
     *                             {@link #routeHeaderObjects} and {@link #exceptionHeaderObjects}), a
     *                             DTO schema name collides, or a {@code @DownloadType} is invalid
     *                             ({@link RouteTableBuilder#downloadMediaTypes})
     */
    @NotNull
    private static Map<String, Object> buildOperation(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull HttpVerb verb,
            @NotNull String path,
            @NotNull String tagName,
            @NotNull List<RouteParameter> parameters,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            int successCode,
            @NotNull SortedSet<Integer> failureCodes,
            @NotNull SortedSet<Integer> problemStatuses,
            @NotNull List<OutcomeSupport.Refusal> refusals,
            @NotNull List<String> throwableQNames,
            @Nullable RouteTableBuilder.IdempotentRoute idempotent,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners) {
        Map<String, Object> operation = new LinkedHashMap<>();
        operation.put(
                "operationId",
                controller.getQName() + "#" + method.getName() + "(" + verb + " " + path + ")");
        operation.put("tags", List.of(tagName));

        String methodDoc = RouteTableBuilder.docTextOf(method.getAnnotationMap());
        if (methodDoc != null) {
            operation.put("summary", methodDoc);
        }

        List<Object> parameterObjects = buildParameterObjects(parameters, resolver);
        if (idempotent != null) {
            parameterObjects.add(idempotencyKeyParameter(idempotent.required()));
        }
        if (!parameterObjects.isEmpty()) {
            operation.put("parameters", parameterObjects);
        }

        KekropMethodParameter bodyParameter = findBodyParameter(method);
        RouteParameter bodyRoute = findBodyRoute(parameters);
        if (bodyParameter != null && bodyRoute != null) {
            operation.put(
                    "requestBody",
                    buildRequestBody(bodyParameter, bodyRoute, resolver, schemas, schemaOwners));
        }

        Map<String, Object> routeHeaders =
                new LinkedHashMap<>(
                        routeHeaderObjects(controller, method, throwableQNames, resolver));
        if (idempotent != null) {
            // After the headers declared by @ResponseHeader (WEB-HANDLER-OPENAPI-21).
            routeHeaders.put(IDEMPOTENT_REPLAYED_HEADER, idempotentReplayedHeader());
        }
        operation.put(
                "responses",
                buildResponses(
                        RouteTableBuilder.downloadMediaTypes(controller, method, returnInfo),
                        method,
                        parameters,
                        returnInfo,
                        successCode,
                        failureCodes,
                        problemStatuses,
                        refusals,
                        throwableQNames,
                        idempotent,
                        resolver,
                        schemas,
                        schemaOwners,
                        routeHeaders));
        return operation;
    }

    /** The response header a replayed idempotent response carries (WEB-HANDLER-IDEMPOTENT-9). */
    private static final String IDEMPOTENT_REPLAYED_HEADER = "Idempotent-Replayed";

    /**
     * The {@code Idempotency-Key} header parameter of an {@code @Idempotent} operation
     * (WEB-HANDLER-OPENAPI-20): a string of format uuid, required as the annotation says.
     */
    @NotNull
    private static Map<String, Object> idempotencyKeyParameter(boolean required) {
        Map<String, Object> parameter = new LinkedHashMap<>();
        parameter.put("name", "Idempotency-Key");
        parameter.put("in", "header");
        parameter.put("required", required);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        schema.put("format", "uuid");
        parameter.put("schema", schema);
        parameter.put(
                "description",
                "A version 4 UUID chosen by the client; a repeat of the same request with the"
                        + " same key is answered with the stored response.");
        return parameter;
    }

    /** The Header Object of {@code Idempotent-Replayed} (WEB-HANDLER-OPENAPI-21). */
    @NotNull
    private static Map<String, Object> idempotentReplayedHeader() {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("description", "Present, with the value true, only on a replayed response.");
        header.put("required", false);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        schema.put("enum", List.of("true"));
        header.put("schema", schema);
        return header;
    }

    // === parameters (path/query/header/cookie)
    // ========================================================

    @NotNull
    private static List<Object> buildParameterObjects(
            @NotNull List<RouteParameter> parameters,
            @NotNull Function<String, KekropClass<?>> resolver) {
        List<Object> result = new ArrayList<>();
        for (RouteParameter parameter : parameters) {
            String in =
                    switch (parameter.source()) {
                        case PATH -> "path";
                        case QUERY -> "query";
                        case HEADER -> "header";
                        case COOKIE -> "cookie";
                        // BODY is its own requestBody, never a "parameter"; CLIENT_IP is
                        // server-derived, never
                        // client-supplied input; INTERCEPTOR is likewise not client-supplied — it
                        // is an
                        // interceptor's own produced value, and the route model carries no
                        // interceptor-reachable-failure-code information yet either
                        // (WEB-HANDLER-OPENAPI-1's own recorded
                        // scope boundary) — none of the three belongs in the OpenAPI "parameters"
                        // array.
                        case BODY, CLIENT_IP, INTERCEPTOR -> null;
                    };
            if (in == null) {
                continue;
            }
            Map<String, Object> parameterObject = new LinkedHashMap<>();
            parameterObject.put("name", parameter.key());
            parameterObject.put("in", in);
            // A path template segment is always mandatory (a URL cannot carry an "optional"
            // segment),
            // regardless of the member's own @Nullable/@Query(def=...) — every other source honours
            // it.
            // A repeated member binds an empty list when its key is absent, so no request lacking
            // it
            // is refused.
            parameterObject.put(
                    "required",
                    "path".equals(in) || (!parameter.repeated() && !parameter.nullable()));
            Map<String, Object> schema = memberSchema(parameter, resolver);
            parameterObject.put("schema", schema);
            // A List<T> header is one header of comma-separated items: OpenAPI's "simple" style.
            if (parameter.repeated() && "header".equals(in)) {
                parameterObject.put("style", "simple");
            }
            if (parameter.docText() != null) {
                parameterObject.put("description", parameter.docText());
            }
            result.add(parameterObject);
        }
        return result;
    }

    @NotNull
    private static Map<String, Object> memberSchema(
            @NotNull RouteParameter parameter, @NotNull Function<String, KekropClass<?>> resolver) {
        Map<String, Object> elementSchema = scalarSchema(parameter.javaTypeName(), resolver);
        // The server ignores a default on a repeated member (an absent key gives an empty list).
        if (parameter.defaultValue() != null && !parameter.repeated()) {
            elementSchema.put(
                    "default", literalFor(parameter.javaTypeName(), parameter.defaultValue()));
        }
        if (!parameter.repeated()) {
            return elementSchema;
        }
        Map<String, Object> arraySchema = new LinkedHashMap<>();
        arraySchema.put("type", "array");
        arraySchema.put("items", elementSchema);
        return arraySchema;
    }

    // === request body
    // ==================================================================================

    @Nullable
    private static KekropMethodParameter findBodyParameter(@NotNull KekropPlainMethod method) {
        for (KekropMethodParameter parameter : method.getParameterList()) {
            if (hasBodyAnnotation(parameter.getAnnotationMap())) {
                return parameter;
            }
        }
        return null;
    }

    @Nullable
    private static RouteParameter findBodyRoute(@NotNull List<RouteParameter> parameters) {
        for (RouteParameter parameter : parameters) {
            if (parameter.source() == ParameterSource.BODY) {
                return parameter;
            }
        }
        return null;
    }

    @NotNull
    private static Map<String, Object> buildRequestBody(
            @NotNull KekropMethodParameter bodyParameter,
            @NotNull RouteParameter bodyRoute,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners) {
        String typeName = bodyRoute.javaTypeName();
        boolean multipart = isMultipart(typeName, resolver);

        Map<String, Object> mediaType = new LinkedHashMap<>();
        // bodyParameter.getType(), never bodyRoute.javaTypeName(): the RouteParameter's own type
        // name is
        // already erased, but the schema half needs the parameter's own FULL generic type
        // node — e.g. KekropPage<UserResponse>'s own UserResponse argument — to resolve a
        // parameterized request body into its own named schema, exactly like a parameterized
        // response.
        // A multipart part binds by the Java field name (WEB-HANDLER-MULTIPART-3), so the body DTO
        // of a multipart
        // route is documented by Java names; a JSON body by its Jackson names
        // (WEB-HANDLER-RECORDS-12).
        mediaType.put(
                "schema",
                typeSchema(
                        bodyParameter.getType(),
                        resolver,
                        schemas,
                        schemaOwners,
                        Map.of(),
                        multipart));
        Object specimen = specimenForType(bodyParameter.getType(), resolver, multipart);
        if (specimen != null) {
            mediaType.put("example", specimen);
        }

        Map<String, Object> content = new LinkedHashMap<>();
        content.put(multipart ? "multipart/form-data" : "application/json", mediaType);

        Map<String, Object> requestBody = new LinkedHashMap<>();
        String bodyDoc = RouteTableBuilder.docTextOf(bodyParameter.getAnnotationMap());
        if (bodyDoc != null) {
            requestBody.put("description", bodyDoc);
        }
        requestBody.put("required", !bodyRoute.nullable());
        requestBody.put("content", content);
        return requestBody;
    }

    /**
     * A body type carrying a field (a plain class's {@link
     * org.kekrop.model.ast.field.classfield.KekropClassField}, or a record's own {@link
     * org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent} — recognised
     * identically) of type {@code UploadedFile} accepts {@code multipart/form-data} (D-level rule stated
     * on {@code Body}'s own javadoc); one without any accepts {@code application/json}. An unresolvable
     * body type (WEB-HANDLER-ROUTETABLE-3) defaults to JSON — the honest, structurally-known answer when nothing further
     * can be derived.
     *
     * @param typeName the declared type name of the {@code @Body}, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return {@code true} when the body type is a plain class or record with a non-static {@code UploadedFile}
     *         member; {@code false} otherwise, an unresolvable type included
     */
    static boolean isMultipart(
            @NotNull String typeName, @NotNull Function<String, KekropClass<?>> resolver) {
        KekropClass<?> resolved = resolver.apply(typeName);
        if (!isDtoLike(resolved)) {
            return false;
        }
        for (KekropField field : resolved.getFieldMap().values()) {
            if (!field.isStatic() && UPLOADED_FILE.equals(field.getType().getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the route method's {@code @Body} is a non-multipart JSON DTO or {@code List} that the generated
     * dispatcher actually checks (WEB-HANDLER-BODYVALIDATION-1, -9, -12; WEB-HANDLER-PATCHFIELD-7 for a body with
     * a {@code PatchField<T>} member) — the one condition
     * both the failure-code set and this document's {@code INVALID_BODY} derive from. It asks
     * {@link BodyCheckGenerator#checks}, the decision the generator itself makes, so a body whose DTO is
     * skipped is never documented as able to answer {@code 422 INVALID_BODY}.
     *
     * @param method   the route method whose {@code @Body} parameter is inspected, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return {@code true} when the method has a {@code @Body} that is not multipart and is checked;
     *         {@code false} when it has none, or the body is multipart, a scalar, a raw {@code List} or a
     *         DTO the check skips. Only the first {@code @Body} parameter decides.
     */
    static boolean hasCheckedJsonBody(
            @NotNull KekropPlainMethod method, @NotNull Function<String, KekropClass<?>> resolver) {
        for (KekropMethodParameter parameter : method.getParameterList()) {
            if (!hasBodyAnnotation(parameter.getAnnotationMap())) {
                continue;
            }
            return !isMultipart(parameter.getType().getName(), resolver)
                    && BodyCheckGenerator.checks(parameter.getType(), resolver);
        }
        return false;
    }

    // === responses
    // ======================================================================================

    /**
     * Builds the {@code responses} object: the success entry, a {@code 304} entry for a
     * {@code @ConditionalGet} route, then one {@code ProblemDetails} entry per failure code. A failure code
     * equal to {@code successCode} keeps the success entry, and so does a route whose own {@code @Status} is
     * {@code 304}: the not-modified entry never replaces an entry already present (WEB-HANDLER-OPENAPI-23).
     *
     * <p>A route that returns a {@code DownloadFile} gets a binary success body under the media types of
     * {@code downloadMediaTypes} instead of the JSON schema and example (WEB-HANDLER-OPENAPI-24).
     *
     * @param downloadMediaTypes the content keys of the success response of a {@code DownloadFile} route, in
     *                        document order ({@link RouteTableBuilder#downloadMediaTypes}); {@code null} for
     *                        any other route
     * @param method          the route method, read for {@code @ConditionalGet} and its parameters
     * @param parameters      the route's resolved parameters, never {@code null}; decide which framework
     *                        failure codes the document may claim
     * @param returnInfo      the resolved return of the route, never {@code null}; a success with a body that is
     *                        no download becomes the {@code application/json} success schema
     * @param successCode     the status of the success entry
     * @param failureCodes    the failure statuses to document, never {@code null}
     * @param problemStatuses the statuses the framework or a thrown type can answer with a {@code ProblemDetails}
     *                        body (the failure codes before the refusal statuses were added), never
     *                        {@code null}; such a status gets that shape next to a refusal's own
     * @param refusals        the refusals of an {@code Outcome} return, never {@code null}, possibly empty;
     *                        each is documented at its own status
     * @param throwableQNames the route's declared throwable types ({@link
     *                        RouteTableBuilder#declaredThrowableQNames}), never {@code null}; the source of
     *                        every error response's {@code code} enum and headers
     * @param idempotent      the route's {@code @Idempotent} settings, {@code null} when it carries none
     * @param resolver        resolves a qualified type name to its model, {@code null} if unknown; never
     *                        {@code null} itself
     * @param schemas         the document's shared schemas, never {@code null}; extended with every schema
     *                        this route reaches
     * @param schemaOwners    the canonical identity behind each {@code schemas} key, never {@code null};
     *                        extended together with it
     * @param routeHeaders    the success response's Header Objects, never {@code null}, possibly empty
     * @return a new mutable map keyed by status code text, never {@code null}
     */
    @NotNull
    private static Map<String, Object> buildResponses(
            @Nullable List<String> downloadMediaTypes,
            @NotNull KekropPlainMethod method,
            @NotNull List<RouteParameter> parameters,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            int successCode,
            @NotNull SortedSet<Integer> failureCodes,
            @NotNull SortedSet<Integer> problemStatuses,
            @NotNull List<OutcomeSupport.Refusal> refusals,
            @NotNull List<String> throwableQNames,
            @Nullable RouteTableBuilder.IdempotentRoute idempotent,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners,
            @NotNull Map<String, Object> routeHeaders) {
        Map<String, Object> responses = new LinkedHashMap<>();

        Map<String, Object> successResponse = new LinkedHashMap<>();
        successResponse.put("description", successDescription(successCode));
        if (!routeHeaders.isEmpty()) {
            successResponse.put("headers", routeHeaders);
        }
        if (downloadMediaTypes != null) {
            // A binary body (WEB-HANDLER-OPENAPI-24): no JSON schema, no example, no DownloadFile
            // schema.
            Map<String, Object> content = new LinkedHashMap<>();
            for (String mediaType : downloadMediaTypes) {
                Map<String, Object> binary = new LinkedHashMap<>();
                binary.put("type", "string");
                binary.put("format", "binary");
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("schema", binary);
                content.put(mediaType, entry);
            }
            successResponse.put("content", content);
        } else if (!returnInfo.bodilessSuccess()) {
            // returnInfo.type(), never returnInfo.typeName(): the latter is already erased,
            // but the schema half needs the FULL generic type node — e.g. KekropPage's own
            // UserResponse argument — to resolve a parameterized return into its own named schema.
            KekropType returnType =
                    Objects.requireNonNull(
                            returnInfo.type(),
                            "a ReturnInfo with a success body always carries its own type node");
            Map<String, Object> mediaType = new LinkedHashMap<>();
            mediaType.put(
                    "schema", typeSchema(returnType, resolver, schemas, schemaOwners, Map.of()));
            Object specimen = specimenForType(returnType, resolver, false);
            if (specimen != null) {
                mediaType.put("example", specimen);
            }
            Map<String, Object> content = new LinkedHashMap<>();
            content.put("application/json", mediaType);
            successResponse.put("content", content);
        }
        responses.put(String.valueOf(successCode), successResponse);

        if (RouteTableBuilder.isConditionalGet(method)) {
            // The not-modified outcome of a @ConditionalGet route: no content, and the ETag it
            // carries
            // (WEB-HANDLER-OPENAPI-23). A route whose own @Status is 304 keeps the success entry
            // above.
            Map<String, Object> notModified = new LinkedHashMap<>();
            notModified.put(
                    "description",
                    "Not Modified: the representation the request's validator names is still current.");
            Map<String, Object> etag = new LinkedHashMap<>();
            etag.put("description", "The entity-tag of the current representation.");
            etag.put("required", true);
            etag.put("schema", Map.of("type", "string"));
            Map<String, Object> notModifiedHeaders = new LinkedHashMap<>();
            notModifiedHeaders.put("ETag", etag);
            notModified.put("headers", notModifiedHeaders);
            responses.putIfAbsent("304", notModified);
        }

        // The same three facts RouteTableBuilder#resolveFailureCodes derives the code SET from —
        // this
        // document can only claim a framework-produced code its own failure-code set already
        // contains.
        ParameterFacts facts = ParameterFacts.of(method, parameters, resolver);

        for (int code : failureCodes) {
            if (code == successCode) {
                // A route whose success code happens to coincide with one of the
                // mechanically-derived
                // failure codes (an unusual @Status choice) keeps the success entry as the one
                // already
                // recorded — never silently overwritten by the generic ProblemDetails shape.
                continue;
            }
            boolean serverError = code >= 500 && code <= 599;
            Map<String, Object> errorResponse = new LinkedHashMap<>();
            errorResponse.put("description", errorDescription(code));
            // The body shapes of the status: the own schema of each refusal with it (a $ref,
            // emitted once), and the
            // problem of a thrown type or of the framework when something other than a refusal
            // reaches the status
            // (WEB-HANDLER-OUTCOME-15, WEB-HANDLER-OUTCOME-16).
            List<Object> shapes = new ArrayList<>();
            for (OutcomeSupport.Refusal refusal : refusals) {
                if (refusal.status() == code) {
                    shapes.add(refusalSchemaRef(refusal, resolver, schemas, schemaOwners));
                }
            }
            if (shapes.isEmpty() || problemStatuses.contains(code)) {
                SortedSet<String> errorCodes =
                        resolveResponseErrorCodes(
                                code,
                                serverError,
                                throwableQNames,
                                resolver,
                                facts.hasValueParam(),
                                facts.hasConvertiblePathParam(),
                                facts.hasBodyParam(),
                                facts.hasCheckedBody(),
                                idempotent);
                Map<String, Object> errorHeaders =
                        exceptionHeaderObjects(code, throwableQNames, resolver);
                if (!errorHeaders.isEmpty()) {
                    errorResponse.put("headers", errorHeaders);
                }
                shapes.add(problemDetailsSchema(errorCodes, !serverError));
            }
            Map<String, Object> mediaType = new LinkedHashMap<>();
            if (shapes.size() == 1) {
                mediaType.put("schema", shapes.getFirst());
            } else {
                Map<String, Object> oneOf = new LinkedHashMap<>();
                oneOf.put("oneOf", shapes);
                mediaType.put("schema", oneOf);
            }
            Map<String, Object> content = new LinkedHashMap<>();
            content.put("application/json", mediaType);
            errorResponse.put("content", content);
            responses.put(String.valueOf(code), errorResponse);
        }
        return responses;
    }

    /**
     * The facts about a route's parameters that decide which framework codes its dispatcher can emit: the same
     * conditions {@link RouteTableBuilder#resolveFailureCodes} reaches the failure statuses from, so this
     * document can only claim a framework-produced code its own failure-code set already contains.
     */
    private record ParameterFacts(
            boolean hasValueParam,
            boolean hasConvertiblePathParam,
            boolean hasBodyParam,
            boolean hasCheckedBody) {

        @NotNull
        static ParameterFacts of(
                @NotNull KekropPlainMethod method,
                @NotNull List<RouteParameter> parameters,
                @NotNull Function<String, KekropClass<?>> resolver) {
            boolean hasValueParam = false;
            boolean hasConvertiblePathParam = false;
            boolean hasBodyParam = false;
            for (RouteParameter parameter : parameters) {
                switch (parameter.source()) {
                    case QUERY, HEADER, COOKIE -> hasValueParam = true;
                    case PATH ->
                            hasConvertiblePathParam |=
                                    !"java.lang.String".equals(parameter.javaTypeName());
                    case BODY -> hasBodyParam = true;
                    default -> {}
                }
            }
            return new ParameterFacts(
                    hasValueParam,
                    hasConvertiblePathParam,
                    hasBodyParam,
                    hasCheckedJsonBody(method, resolver));
        }
    }

    /**
     * Every {@code code} value the route can answer with through a thrown type, the framework or the idempotency
     * handling, over all the statuses of {@code failureCodes}: the union of {@link #resolveResponseErrorCodes}.
     * The codes a refusal of an {@code Outcome} route must not take (WEB-HANDLER-OUTCOME-9).
     *
     * @param method          the route method
     * @param parameters      the route's parameters, which decide the framework codes
     * @param failureCodes    the failure-code set of the route without its refusals
     * @param throwableQNames the thrown types of the method and of its interceptors
     * @param idempotent      the route's {@code @Idempotent} settings, {@code null} when it is not idempotent
     * @param resolver        resolves a qualified type name to its model, {@code null} if unknown
     * @return a new sorted set, never {@code null}
     * @throws RouteTableException if a declared throwable carries a malformed {@code @ErrorCode}
     */
    @NotNull
    static SortedSet<String> failureErrorCodes(
            @NotNull KekropPlainMethod method,
            @NotNull List<RouteParameter> parameters,
            @NotNull SortedSet<Integer> failureCodes,
            @NotNull List<String> throwableQNames,
            @Nullable RouteTableBuilder.IdempotentRoute idempotent,
            @NotNull Function<String, KekropClass<?>> resolver) {
        ParameterFacts facts = ParameterFacts.of(method, parameters, resolver);
        SortedSet<String> codes = new TreeSet<>();
        for (int status : failureCodes) {
            codes.addAll(
                    resolveResponseErrorCodes(
                            status,
                            status >= 500 && status <= 599,
                            throwableQNames,
                            resolver,
                            facts.hasValueParam(),
                            facts.hasConvertiblePathParam(),
                            facts.hasBodyParam(),
                            facts.hasCheckedBody(),
                            idempotent));
        }
        return codes;
    }

    /**
     * The possible {@code code} values for one error response: the codes of
     * every recognized exception the operation maps to {@code status} — the closest {@code @ErrorCode}
     * in {@link RouteTableBuilder#resolveErrorCode}'s own superclass walk, or {@link
     * RouteTableBuilder#statusDerivedErrorCode}'s fallback — plus the framework-produced code for {@code
     * status}, where this build's own generated dispatcher can actually emit one mechanically
     * (WEB-HANDLER-ERRORCODES-1). The throwables are the route method's own plus every applied
     * interceptor's declared {@code before(...)} ones (WEB-HANDLER-FAILURECODES-6); codes reached through an
     * interceptor's own parameters stay out (WEB-HANDLER-FAILURECODES-9). Returns an empty set when
     * nothing is derivable — the caller then documents {@code code} as a plain string, never a guessed
     * enum.
     *
     * <p><b>{@code status == 500} is a special case, not merely the first of many 5xx statuses.</b>
     * The set is {@code INTERNAL_ERROR} (the uncaught path, and the code of any 500 throwable without an
     * explicit one) plus the explicit {@code @ErrorCode} of every declared throwable that is a {@code
     * org.kekrop.web.KekropWebException} and resolves to 500 or to no status at all: since {@code
     * DispatcherGenerator#buildHandlerClass} gives exactly those their own catch, which
     * writes that code (WEB-HANDLER-ERRORHEADERS-3). A declared throwable that is not a {@code
     * KekropWebException} gets no catch and reaches the wire only as {@code INTERNAL_ERROR}, so it adds
     * nothing; no status-derived fallback code is ever listed for 500. The
     * {@code KekropWebException} test is the dispatcher's own skip-condition test, so the document and the
     * catch cannot drift apart (WEB-HANDLER-ERRORSCHEMA-9).
     *
     * @param status          the response status being documented
     * @param serverError     whether {@code status} is 5xx
     * @param throwableQNames the route's declared throwable types ({@link
     *                        RouteTableBuilder#declaredThrowableQNames}), never {@code null}
     * @param resolver        resolves a class by qualified name, returns {@code null} when unknown
     * @param hasValueParam   the route binds a query, header or cookie member
     * @param hasConvertiblePathParam the route binds a path member that can fail to convert
     * @param hasBodyParam    the route declares a {@code @Body}
     * @param hasCheckedBody  the route's JSON body is checked for required members
     * @return a new mutable sorted set of {@code code} values, never {@code null}, empty when none is
     *         derivable
     * @throws RouteTableException if a declared throwable carries a malformed {@code @ErrorCode}
     */
    @NotNull
    private static SortedSet<String> resolveResponseErrorCodes(
            int status,
            boolean serverError,
            @NotNull List<String> throwableQNames,
            @NotNull Function<String, KekropClass<?>> resolver,
            boolean hasValueParam,
            boolean hasConvertiblePathParam,
            boolean hasBodyParam,
            boolean hasCheckedBody,
            @Nullable RouteTableBuilder.IdempotentRoute idempotent) {
        SortedSet<String> codes = new TreeSet<>();
        for (String qName : throwableQNames) {
            Integer mappedStatus =
                    RouteTableBuilder.resolveStatusCode(qName, resolver, new HashSet<>());
            if (status == 500) {
                // Mirrors DispatcherGenerator's catch condition: a KekropWebException resolving to
                // 500 or to
                // no status is an effective 500 with its own catch; anything else adds nothing
                // here.
                boolean effective500 =
                        (mappedStatus == null || mappedStatus == 500)
                                && RouteTableBuilder.isSubtypeOf(
                                        qName,
                                        DispatcherGenerator.KEKROP_WEB_EXCEPTION_QNAME,
                                        resolver);
                String explicit =
                        effective500
                                ? RouteTableBuilder.resolveErrorCode(
                                        qName, resolver, new HashSet<>())
                                : null;
                if (explicit != null) {
                    codes.add(explicit);
                }
                continue;
            }
            if (mappedStatus == null || mappedStatus != status) {
                continue;
            }
            String explicit = RouteTableBuilder.resolveErrorCode(qName, resolver, new HashSet<>());
            if (serverError) {
                // the existing safety rule stays — a 5xx never surfaces a
                // status-derived fallback (it is always INTERNAL_ERROR anyway, added below), only
                // an
                // explicit @ErrorCode a user exception actually declares.
                if (explicit != null) {
                    codes.add(explicit);
                }
            } else {
                codes.add(
                        explicit != null
                                ? explicit
                                : RouteTableBuilder.statusDerivedErrorCode(status));
            }
        }
        if (serverError) {
            if (idempotent != null && status == 500) {
                // The store refuses a response carrying Set-Cookie with a 500 of its own code
                // (WEB-HANDLER-OPENAPI-22).
                codes.add("IDEMPOTENCY_RESPONSE_SET_COOKIE");
            }
            codes.add("INTERNAL_ERROR");
            return codes;
        }
        if (idempotent != null) {
            // Restated from the dispatcher's own idempotency handling (WEB-HANDLER-IDEMPOTENT-6,
            // -7, -10).
            if (status == 400) {
                codes.add("INVALID_IDEMPOTENCY_KEY");
                if (idempotent.required()) {
                    codes.add("IDEMPOTENCY_KEY_REQUIRED");
                }
            }
            if (status == 409) {
                codes.add("IDEMPOTENCY_KEY_IN_PROGRESS");
            }
            if (status == 422 && idempotent.requestFingerprint()) {
                // Only a fingerprinted route can answer it (WEB-HANDLER-OPENAPI-22).
                codes.add("IDEMPOTENCY_KEY_REUSED");
            }
        }
        // The framework's own mechanically-thrown codes, restated here from the exact conditions
        // DispatcherGenerator#buildHandlerClass already ties them to (WEB-HANDLER-ERRORCODES-1) —
        // never re-derived
        // independently, so this can never claim a code this build's own dispatcher could not emit.
        if (status == 400 && hasBodyParam) {
            // The only automatic 400 left after KekropJsonParseException /
            // KekropMultipartParseException (MALFORMED_REQUEST) and the generic
            // KekropBadRequestException
            // catch (a missing mandatory multipart part) — all tied to a route declaring an @Body.
            codes.add("MALFORMED_REQUEST");
            codes.add("BAD_REQUEST");
        }
        if (status == 404 && hasConvertiblePathParam) {
            // A path value that does not convert answers ParameterProblem.unresolvablePath(...) —
            // the
            // router's own not-found problem.
            codes.add("NOT_FOUND");
        }
        if (status == 415 && hasBodyParam) {
            // A content-type mismatch on either a JSON or a multipart @Body answers
            // ProblemDetails.unsupportedMediaType(...) / KekropUnsupportedMediaTypeException, both
            // carrying UNSUPPORTED_MEDIA_TYPE (WEB-CORE-EXCEPTION-5).
            codes.add("UNSUPPORTED_MEDIA_TYPE");
        }
        if (status == 408 && hasBodyParam) {
            // The SAME condition RouteTableBuilder#resolveFailureCodes reached 408 from: a body
            // read
            // below the minimum data rate answers REQUEST_TIMEOUT (WEB-HANDLER-FAILURECODES-7).
            codes.add("REQUEST_TIMEOUT");
        }
        if (status == 422 && hasValueParam) {
            // The SAME condition RouteTableBuilder#resolveFailureCodes reached 422 from: the
            // generated validation stage answers every missing/unconvertible/out-of-range query,
            // header
            // or cookie value — PageQuery's range check included — under this one code.
            codes.add("INVALID_PARAMETER");
        }
        if (status == 422 && hasCheckedBody) {
            // The SAME condition RouteTableBuilder#resolveFailureCodes reached 422 from for a JSON
            // DTO or
            // List body: the generated required-member check answers INVALID_BODY
            // (WEB-HANDLER-BODYVALIDATION-4).
            codes.add("INVALID_BODY");
        }
        return codes;
    }

    @NotNull
    private static Map<String, Object> problemDetailsSchema(
            @NotNull SortedSet<String> codes, boolean includeErrors) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(PROBLEM_DETAILS_FIELDS.get(0), scalarSchema("int", null));
        properties.put(PROBLEM_DETAILS_FIELDS.get(1), scalarSchema("java.lang.String", null));
        properties.put(PROBLEM_DETAILS_FIELDS.get(2), scalarSchema("java.lang.String", null));
        properties.put("code", errorCodeSchema(codes));
        if (includeErrors) {
            // Every 5xx response documents code only, never errors (a 5xx never carries
            // violations, "the existing safety rule stays").
            properties.put("errors", violationsSchema());
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        return schema;
    }

    /** A plain string when {@code codes} is empty — nothing derivable, never a guessed enum — otherwise
     * a {@code string} restricted to exactly the mechanically-derived set. */
    @NotNull
    private static Map<String, Object> errorCodeSchema(@NotNull SortedSet<String> codes) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        if (!codes.isEmpty()) {
            schema.put("enum", new ArrayList<>(codes));
        }
        return schema;
    }

    @NotNull
    private static Map<String, Object> violationsSchema() {
        Map<String, Object> itemProperties = new LinkedHashMap<>();
        itemProperties.put(VIOLATION_FIELDS.get(0), scalarSchema("java.lang.String", null));
        itemProperties.put(VIOLATION_FIELDS.get(1), scalarSchema("java.lang.String", null));
        // `in` names the request source of a bound value (OpenAPI's own parameter
        // `in` vocabulary), `allowed` lists an unknown enum value's accepted constants. Both are
        // omitted
        // from a body when absent, so neither is a required property.
        Map<String, Object> inSchema = scalarSchema("java.lang.String", null);
        inSchema.put("enum", List.of("query", "header", "cookie"));
        itemProperties.put(VIOLATION_FIELDS.get(2), inSchema);
        Map<String, Object> allowedSchema = new LinkedHashMap<>();
        allowedSchema.put("type", "array");
        allowedSchema.put("items", scalarSchema("java.lang.String", null));
        itemProperties.put(VIOLATION_FIELDS.get(3), allowedSchema);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "object");
        item.put("properties", itemProperties);
        Map<String, Object> array = new LinkedHashMap<>();
        array.put("type", "array");
        array.put("items", item);
        return array;
    }

    @NotNull
    private static String successDescription(int code) {
        return switch (code) {
            case 200 -> "OK";
            case 201 -> "Created";
            case 202 -> "Accepted";
            case 204 -> "No Content";
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 409 -> "Conflict";
            case 415 -> "Unsupported Media Type";
            case 422 -> "Unprocessable Content";
            case 500 -> "Internal Server Error";
            default -> "Response " + code;
        };
    }

    /**
     * The description of an error response: the problem title the runtime writes for {@code status}
     * (WEB-HANDLER-OPENAPI-10). Restates {@code ProblemDetails.titleFor} of {@code kekrop-web-core} by hand
     * because this module's main sources never depend on that module (WEB-HANDLER-CLASSPATH-2); a test
     * compares the two for every status 100-599. 500 is the full RFC 9110 phrase, a status without a
     * standard phrase is {@code "Error"}.
     *
     * <p>Package-private so that test can reach it.
     */
    @NotNull
    static String errorDescription(int status) {
        return switch (status) {
            case 100 -> "Continue";
            case 101 -> "Switching Protocols";
            case 102 -> "Processing";
            case 103 -> "Early Hints";
            case 200 -> "OK";
            case 201 -> "Created";
            case 202 -> "Accepted";
            case 203 -> "Non Authoritative Information";
            case 204 -> "No Content";
            case 205 -> "Reset Content";
            case 206 -> "Partial Content";
            case 207 -> "Multi-Status";
            case 300 -> "Multiple Choices";
            case 301 -> "Moved Permanently";
            case 302 -> "Found";
            case 303 -> "See Other";
            case 304 -> "Not Modified";
            case 305 -> "Use Proxy";
            case 307 -> "Temporary Redirect";
            case 308 -> "Permanent Redirect";
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 402 -> "Payment Required";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 406 -> "Not Acceptable";
            case 407 -> "Proxy Authentication Required";
            case 408 -> "Request Timeout";
            case 409 -> "Conflict";
            case 410 -> "Gone";
            case 411 -> "Length Required";
            case 412 -> "Precondition Failed";
            case 413 -> "Payload Too Large";
            case 414 -> "URI Too Long";
            case 415 -> "Unsupported Media Type";
            case 416 -> "Range Not Satisfiable";
            case 417 -> "Expectation Failed";
            case 418 -> "I'm a Teapot";
            case 420 -> "Enhance your Calm";
            case 421 -> "Misdirected Request";
            case 422 -> "Unprocessable Entity";
            case 423 -> "Locked";
            case 424 -> "Failed Dependency";
            case 426 -> "Upgrade Required";
            case 428 -> "Precondition Required";
            case 429 -> "Too Many Requests";
            case 431 -> "Request Header Fields Too Large";
            case 451 -> "Unavailable for Legal Reason";
            case 500 -> "Internal Server Error";
            case 501 -> "Not Implemented";
            case 502 -> "Bad Gateway";
            case 503 -> "Service Unavailable";
            case 504 -> "Gateway Timeout";
            case 505 -> "HTTP Version Not Supported";
            case 507 -> "Insufficient Storage";
            case 508 -> "Loop Detected";
            case 510 -> "Not Extended";
            case 511 -> "Network Authentication Required";
            default -> "Error";
        };
    }

    // === schema derivation (scalars, enums, DTOs, arrays)
    // =============================================

    /**
     * The set of Java types this generator can render as a JSON Schema scalar directly, mirroring
     * {@code RouteTableBuilder#ACCEPTED_MEMBER_TYPES} plus the two floating-point types a general DTO
     * field may legitimately declare that a route/group member (whose accepted set pins)
     * never does.
     *
     * <p>Package-private ({@code SocketAsyncApiGenerator}) — schema derivation is genuinely
     * shared between the OpenAPI and AsyncAPI fragment generators (they differ in vocabulary, never in
     * how a Java type becomes a JSON Schema fragment), unlike the small per-class annotation-reading
     * helpers below, which stay duplicated on purpose (see this class's own {@code hasAnnotationNamed}).
     */
    static boolean isKnownScalar(@NotNull String javaTypeName) {
        return switch (javaTypeName) {
            case "int",
                    "long",
                    "double",
                    "float",
                    "boolean",
                    "java.lang.Integer",
                    "java.lang.Long",
                    "java.lang.Double",
                    "java.lang.Float",
                    "java.lang.Boolean",
                    "java.lang.String",
                    "java.math.BigDecimal",
                    "java.time.LocalDate",
                    "java.time.Instant" ->
                    true;
            default -> false;
        };
    }

    /** Package-private — see {@link #isKnownScalar} for why schema derivation is shared. */
    @NotNull
    static Map<String, Object> scalarSchema(
            @NotNull String javaTypeName, @Nullable Function<String, KekropClass<?>> resolver) {
        Map<String, Object> schema = new LinkedHashMap<>();
        switch (javaTypeName) {
            case "int", "java.lang.Integer" -> {
                schema.put("type", "integer");
                schema.put("format", "int32");
            }
            case "long", "java.lang.Long" -> {
                schema.put("type", "integer");
                schema.put("format", "int64");
            }
            case "double", "java.lang.Double" -> {
                schema.put("type", "number");
                schema.put("format", "double");
            }
            case "float", "java.lang.Float" -> {
                schema.put("type", "number");
                schema.put("format", "float");
            }
            case "boolean", "java.lang.Boolean" -> schema.put("type", "boolean");
            case "java.lang.String" -> schema.put("type", "string");
            case "java.math.BigDecimal" -> schema.put("type", "number");
            case "java.time.LocalDate" -> {
                schema.put("type", "string");
                schema.put("format", "date");
            }
            case "java.time.Instant" -> {
                schema.put("type", "string");
                schema.put("format", "date-time");
            }
            default -> {
                if (resolver != null
                        && resolver.apply(javaTypeName) instanceof KekropEnum enumClass) {
                    return enumSchema(enumClass);
                }
                // Outside the accepted set and not a resolvable enum: nothing further can be
                // derived
                // honestly — an empty schema, never a guessed shape (WEB-HANDLER-ROUTETABLE-3's own
                // "contributes nothing
                // further" rule).
            }
        }
        return schema;
    }

    /**
     * The schema of an enum: a {@code string} whose {@code enum} list is the constants' codes in declaration
     * order (WEB-HANDLER-ENUMCODE-3). Package-private — see {@link #isKnownScalar} for why schema
     * derivation is shared.
     *
     * <p>Why it goes through {@link EnumCodes#codesOf}: that call also refuses a blank or duplicate code
     * (WEB-HANDLER-ENUMCODE-2), so every document path that lists an enum is covered here.
     *
     * @param enumClass the enum to describe, never {@code null}
     * @return a new mutable schema map with the keys {@code type} and {@code enum}, never {@code null}
     * @throws RouteTableException if the enum has a blank or duplicate code, or a {@code @Code} without a
     *                             string value
     */
    @NotNull
    static Map<String, Object> enumSchema(@NotNull KekropEnum enumClass) {
        List<Object> constants = new ArrayList<>(EnumCodes.codesOf(enumClass));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        schema.put("enum", constants);
        return schema;
    }

    /**
     * The schema for a request/response body's own top-level type by NAME ALONE — a known scalar, an
     * enum, or a {@code $ref} pointing at a non-generic DTO's, or a {@code @Variants} union's, own entry in
     * {@code schemas}.
     * A generic reference has no type-argument information to offer through a bare name (use
     * {@link #typeSchema(KekropType, Function, Map, Map, Map)} instead whenever the full type NODE, not
     * merely its erased name, is in hand — every live call site in this generator is). Kept, and still
     * reachable, only as the honest fallback for a caller with genuinely nothing but a name (this
     * generator's own {@link #kekropTypeSchema(KekropType, Function, Map)} legacy overload's own
     * primitive/simple-type path, which can never itself resolve to a DTO).
     */
    @NotNull
    static Map<String, Object> typeSchema(
            @NotNull String typeName,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas) {
        if (isKnownScalar(typeName)) {
            return scalarSchema(typeName, resolver);
        }
        if (TEXT_VALUE_TYPES.contains(typeName)) {
            return textSchema();
        }
        if (UPLOADED_FILE.equals(typeName)) {
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("type", "string");
            schema.put("format", "binary");
            return schema;
        }
        KekropClass<?> resolved = resolver.apply(typeName);
        if (UnionSupport.isAnnotated(resolved)) {
            return unionSchemaRef(resolved, resolver, schemas, new HashMap<>());
        }
        if (resolved instanceof KekropEnum enumClass) {
            return enumSchema(enumClass);
        }
        if (isDtoLike(resolved)) {
            // No type-argument information travels through a bare name — always the non-generic
            // (FQN
            // key) path, and no cross-call collision tracking is possible from a name alone either
            // (a
            // throwaway owners map; see dtoSchemaRef's own javadoc for what that map is for).
            return dtoSchemaRef(resolved, List.of(), resolver, schemas, new HashMap<>());
        }
        // Unresolvable outside the classes this run can reach (WEB-HANDLER-ROUTETABLE-3): an honest
        // empty schema.
        return new LinkedHashMap<>();
    }

    /**
     * The schema for one type NODE — a known scalar, an enum, a {@code List<T>} (recursively, so nested
     * generics resolve correctly), a type VARIABLE resolved through {@code substitution}, or a {@code
     * $ref} pointing at a DTO's own entry in {@code schemas} (widened by for a
     * PARAMETERIZED DTO reference — {@code KekropPage<UserResponse>} and the like). A DTO is never
     * inlined here: {@link #dtoSchemaRef} emits its {@code object} schema into {@code schemas}, once per
     * fragment per distinct parameterization, and this method always returns a reference to that entry. A
     * {@code @Variants} union is referenced the same way, through {@link #unionSchemaRef}; the AsyncAPI
     * generator reaches it through this method too, which is why a union has the one shape in both documents
     * (WEB-HANDLER-VARIANTS-8, -11).
     *
     * <p><b>Type variables:</b> a field typed {@code T}
     * (or {@code List<T>}) is a {@link KekropTypeVariable} node; {@code substitution} carries the CURRENT
     * enclosing generic parameterization's own name-to-actual-type binding (built once per {@code
     * dtoSchemaRef} call, from that DTO's own declared type parameters — {@link
     * KekropPlainClass#getTypeParameterList()} or {@link KekropRecord#getTypeParameterList()}, read
     * through {@link #typeParametersOf} — zipped against its actual arguments — {@code
     * Map.of()} at every top-level call site, since a route's own
     * return/body type carries no enclosing generic context of its own). A variable absent from {@code
     * substitution} — a raw (unparameterized) reference, or one belonging to a scope this call never
     * entered — resolves to the honest empty schema (WEB-HANDLER-ROUTETABLE-3's own "contributes nothing further, never a
     * guess" rule), never a guess.
     *
     * @param substitution the enclosing generic parameterization's own type-parameter-name -&gt; actual
     *                     type binding, {@code Map.of()} for a call with no enclosing generic context
     */
    @NotNull
    static Map<String, Object> typeSchema(
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners,
            @NotNull Map<String, KekropType> substitution) {
        return typeSchema(type, resolver, schemas, schemaOwners, substitution, false);
    }

    /**
     * {@link #typeSchema(KekropType, Function, Map, Map, Map)} with a naming mode for the DTO this call itself
     * reaches: {@code javaNames} documents that DTO's members by their Java names (a multipart body DTO,
     * WEB-HANDLER-MULTIPART-3) instead of their Jackson names. It applies to that one DTO only: every type nested
     * below it is described by the default rule.
     *
     * @param type         the type node to describe, never {@code null}
     * @param resolver     resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param schemas      the fragment's {@code components.schemas}, which receives every DTO and union emitted,
     *                     never {@code null}
     * @param schemaOwners the schema key to the canonical id of its owner, for collision detection, never {@code null}
     * @param substitution the enclosing parameterization's type-variable binding, never {@code null}; may be empty
     * @param javaNames    {@code true} to name the members of the DTO reached by this call by their Java names
     * @return the schema or a {@code $ref} to it, never {@code null}
     * @throws RouteTableException if a union is malformed or two types claim one schema key
     */
    @NotNull
    private static Map<String, Object> typeSchema(
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners,
            @NotNull Map<String, KekropType> substitution,
            boolean javaNames) {
        return switch (type) {
            case KekropTypeVariable variable -> {
                KekropType actual = substitution.get(variable.getName());
                if (actual == null) {
                    yield new LinkedHashMap<>();
                }
                // 'actual' is already grounded relative to the CALLER's own scope (dtoSchemaRef
                // only ever
                // places a grounded type into a substitution map — see its own javadoc), so it
                // carries no
                // further pending substitution of its own.
                yield typeSchema(actual, resolver, schemas, schemaOwners, Map.of());
            }
            case KekropComplexType complex -> {
                if (LIST.equals(complex.getName()) && complex.getArgumentList().size() == 1) {
                    KekropType elementType = complex.getArgumentList().getFirst().getType();
                    Map<String, Object> arraySchema = new LinkedHashMap<>();
                    arraySchema.put("type", "array");
                    arraySchema.put(
                            "items",
                            typeSchema(elementType, resolver, schemas, schemaOwners, substitution));
                    yield arraySchema;
                }
                String typeName = complex.getName();
                if (isKnownScalar(typeName)) {
                    yield scalarSchema(typeName, resolver);
                }
                if (TEXT_VALUE_TYPES.contains(typeName)) {
                    yield textSchema();
                }
                if (UPLOADED_FILE.equals(typeName)) {
                    Map<String, Object> schema = new LinkedHashMap<>();
                    schema.put("type", "string");
                    schema.put("format", "binary");
                    yield schema;
                }
                KekropClass<?> resolved = resolver.apply(typeName);
                if (UnionSupport.isAnnotated(resolved)) {
                    yield unionSchemaRef(resolved, resolver, schemas, schemaOwners);
                }
                if (resolved instanceof KekropEnum enumClass) {
                    yield enumSchema(enumClass);
                }
                if (isDtoLike(resolved)) {
                    List<KekropType> typeArguments = new ArrayList<>();
                    for (KekropTypeArgument argument : complex.getArgumentList()) {
                        // Ground every argument through the CURRENT substitution first (e.g. a
                        // field typed
                        // Envelope<T> inside a DTO itself generic over T) — dtoSchemaRef's own new
                        // substitution, built from THESE arguments, must never carry a variable
                        // belonging to
                        // an outer scope it does not itself resolve.
                        typeArguments.add(substituteType(argument.getType(), substitution));
                    }
                    yield dtoSchemaRef(
                            resolved, typeArguments, resolver, schemas, schemaOwners, javaNames);
                }
                // Unresolvable outside the classes this run can reach (WEB-HANDLER-ROUTETABLE-3):
                // an honest empty schema.
                yield new LinkedHashMap<>();
            }
            // A primitive/simple type carries no type variables to substitute — the plain,
            // name-keyed path
            // already covers it (and can never itself resolve to a DTO).
            default -> typeSchema(type.getName(), resolver, schemas);
        };
    }

    /**
     * A {@code $ref} to the component schema of a {@code @Variants} union, emitting it on first use: a {@code oneOf}
     * of one {@code $ref} per variant (each emitted through {@link #dtoSchemaRef}) and a {@code discriminator}
     * whose {@code propertyName} is {@code by} and whose {@code mapping} sends every tag to its variant
     * (WEB-HANDLER-VARIANTS-8). The key is reserved before the variants are emitted, so a variant that holds its
     * own union ends the recursion, exactly as for a self-referencing DTO. The schema is keyed by the union's
     * qualified name.
     *
     * @param annotated    the type that carries {@code @Variants}, never {@code null}
     * @param resolver     resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param schemas      the fragment's {@code components.schemas}, which receives the union and every variant it
     *                     emits, never {@code null}
     * @param schemaOwners the schema key to the canonical id of the type that owns it, for collision detection,
     *                     never {@code null}
     * @return a new {@code $ref} map to the union's schema, never {@code null}
     * @throws RouteTableException if the union is malformed or its schema name collides with another type's
     */
    @NotNull
    private static Map<String, Object> unionSchemaRef(
            @NotNull KekropClass<?> annotated,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners) {
        UnionSupport.Union union = UnionSupport.resolve(annotated, resolver);
        String key = annotated.getQName();
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("$ref", "#/components/schemas/" + key);
        String existingOwner = schemaOwners.get(key);
        if (existingOwner != null) {
            if (!existingOwner.equals(key)) {
                throw new RouteTableException(
                        "generated OpenAPI schema name '"
                                + key
                                + "' collides between '"
                                + existingOwner
                                + "' and '"
                                + key
                                + "' (naming rule)");
            }
            return ref;
        }
        schemaOwners.put(key, key);
        schemas.put(key, new LinkedHashMap<>()); // reserved before the variants are emitted
        List<Object> oneOf = new ArrayList<>();
        Map<String, Object> mapping = new LinkedHashMap<>();
        for (UnionSupport.Variant variant : union.variants()) {
            Map<String, Object> variantRef =
                    dtoSchemaRef(variant.type(), List.of(), resolver, schemas, schemaOwners);
            oneOf.add(new LinkedHashMap<>(variantRef));
            mapping.put(variant.tag(), variantRef.get("$ref"));
        }
        Map<String, Object> discriminator = new LinkedHashMap<>();
        discriminator.put("propertyName", union.by());
        discriminator.put("mapping", mapping);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("oneOf", oneOf);
        schema.put("discriminator", discriminator);
        schemas.put(key, schema);
        return ref;
    }

    /**
     * Rebuilds {@code type} with every {@link KekropTypeVariable} it carries — at any depth, including
     * inside its own type-argument list — replaced through {@code substitution}, leaving one absent from
     * {@code substitution} untouched (never guessed; {@link #typeSchema(KekropType, Function, Map, Map,
     * Map)}'s own variable branch is what turns an eventually-still-unresolved one into the honest empty
     * schema). A leaf with no type arguments, or a node with nothing to substitute, is returned unchanged
     * (never a needless copy). Package-private because {@link BodyCheckGenerator} grounds member types the
     * same way, so the schema and the body check never resolve a generic member differently.
     *
     * @param type         the type to ground, never {@code null}
     * @param substitution type-variable name to the actual type, never {@code null}; may be empty
     * @return {@code type} itself when nothing in it is substituted, otherwise a new type; never {@code null}
     */
    @NotNull
    static KekropType substituteType(
            @NotNull KekropType type, @NotNull Map<String, KekropType> substitution) {
        if (substitution.isEmpty()) {
            return type;
        }
        return switch (type) {
            case KekropTypeVariable variable -> {
                KekropType actual = substitution.get(variable.getName());
                yield actual != null ? actual : type;
            }
            case KekropComplexType complex when !complex.getArgumentList().isEmpty() -> {
                List<KekropTypeArgument> newArguments = new ArrayList<>();
                boolean changed = false;
                for (KekropTypeArgument argument : complex.getArgumentList()) {
                    KekropType substituted = substituteType(argument.getType(), substitution);
                    changed |= substituted != argument.getType();
                    newArguments.add(new KekropTypeArgumentBuilder(substituted).build());
                }
                if (!changed) {
                    yield type;
                }
                yield new KekropComplexTypeBuilder()
                        .withQName(complex.getName())
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        newArguments.toArray(new KekropTypeArgument[0])))
                        .withAnnotationMap(complex.getAnnotationMap())
                        .build();
            }
            default -> type;
        };
    }

    /**
     * Emits {@code dto}'s own {@code object} schema into {@code schemas} the first time this exact
     * parameterization is reached in this fragment, and returns a {@code $ref} pointing at it every
     * time — the FIRST reach included, so the fragment's operations never carry an inline copy
     * ("structural uniqueness beats derived uniqueness", the same rule established for
     * a generated registrar's own name).
     *
     * <p><b>{@code dto} is a plain class or a record.</b> A {@link KekropRecord}'s own
     * components describe its object schema exactly like a {@link KekropPlainClass}'s own declared
     * fields — both expose their state through the shared {@link KekropField} base ({@code
     * getFieldMap()}, itself declared on {@link KekropClass}) — so this method, and every property it
     * derives (the schema key, the generic-parameterization naming rule below, the properties loop),
     * apply identically to either kind; {@link #isDtoLike} is the single gate every caller of this
     * method already passes through. A record's own type parameters (JLS record generics, e.g. {@code
     * record Box<T>(T value)}) are read through {@link #typeParametersOf}, the one place the two kinds'
     * otherwise-unrelated {@code getTypeParameterList()} accessors are reconciled.
     *
     * <p><b>The schema key:</b> a non-generic DTO (or a raw,
     * unparameterized reference to a generic one — {@code typeArguments} empty, or {@code dto} itself
     * declares no type parameters) keys by its own fully qualified class name.
     * A genuinely PARAMETERIZED reference — {@code typeArguments} non-empty and {@code dto} itself
     * generic — keys by a short generated name instead (WEB-HANDLER-GENERICS-1):
     * every type argument's own simple name, in order,
     * followed by {@code dto}'s own simple name with one leading {@code "Kekrop"} dropped — {@code
     * KekropPage<UserResponse>} -&gt; {@code UserResponsePage}; {@code Envelope<A, B>} -&gt; {@code
     * ABEnvelope}.
     *
     * <p><b>Collision is a build ERROR, never a silent overwrite or a guessed suffix.</b> {@code
     * schemaOwners} carries the CANONICAL identity ({@code dto}'s own FQN, plus its grounded argument
     * FQNs for the parameterized case) every key currently in {@code schemas} was generated from —
     * shared across this whole {@code generate()} call, exactly like {@code schemas} itself. A key
     * already present with a DIFFERENT canonical identity means two distinct types generated the
     * identical short name; a key already present with the SAME identity is the ordinary dedup case
     * (the same DTO/parameterization reached twice) and returns the existing {@code $ref}, unchanged.
     *
     * <p>The key is reserved in {@code schemas} <b>before</b> recursing over {@code dto}'s own declared
     * fields, precisely so a field whose own type is this same DTO/parameterization (directly, or
     * through a {@code List<T>}) sees the key already present and returns the identical {@code $ref}
     * instead of recursing forever — a self-referencing DTO is therefore described correctly, in exactly
     * the shape OpenAPI's {@code $ref} mechanism exists for, rather than a cycle cut with an empty
     * {@code object}.
     *
     * <p><b>Property names</b> are the Jackson names (WEB-HANDLER-RECORDS-12, {@link JacksonNames}), in
     * {@code properties} and in {@code required} alike.
     *
     * <p><b>{@code required}</b> lists every non-static member that is a primitive or is not
     * {@code @Nullable} (WEB-HANDLER-RECORDS-11): {@code KekropJson} omits a {@code null} member, so only a
     * {@code @Nullable} reference member may be absent from a payload. {@link BodyCheckGenerator} applies the
     * same rule to a request, so the document and the server agree. The array is omitted when it would be
     * empty, because OpenAPI 3.0 requires at least one entry.
     *
     * @param dto           the plain class or record to describe, never {@code null}
     * @param typeArguments the actual type arguments this reference carries, already grounded relative
     *                      to the CALLER's own scope (never containing a type variable this call itself
     *                      would need to resolve) — empty for a non-generic DTO or a raw reference
     * @param resolver      resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param schemas       the fragment's {@code components/schemas}, to which this call adds the schema of
     *                      {@code dto} and of every DTO it reaches; never {@code null}
     * @param schemaOwners  schema key to the canonical identity it was generated from, shared across the whole
     *                      fragment and updated here; never {@code null}
     * @return a {@code $ref} to the schema of {@code dto}, never {@code null}
     * @throws RouteTableException if the generated short name of this parameterisation equals the one an
     *                             already-emitted, different type produced
     */
    @NotNull
    static Map<String, Object> dtoSchemaRef(
            @NotNull KekropClass<?> dto,
            @NotNull List<KekropType> typeArguments,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners) {
        return dtoSchemaRef(dto, typeArguments, resolver, schemas, schemaOwners, false);
    }

    /**
     * {@link #dtoSchemaRef(KekropClass, List, Function, Map, Map)} with a naming mode: {@code javaNames} names the
     * members of {@code dto} by their Java names and keeps a {@code @JsonIgnore} member, because a multipart part
     * binds by the Java field name (WEB-HANDLER-MULTIPART-3). When that schema would differ from the Jackson-name one
     * ({@link #namesDifferFromJackson}) it is emitted under the key plus {@code Multipart}, so the two never share a
     * key while they disagree (WEB-HANDLER-RECORDS-13); otherwise both modes share the plain key. Every other
     * parameter and the exception are as in the five-argument overload.
     *
     * @param javaNames {@code true} for the Java-name schema of a multipart body DTO
     */
    @NotNull
    private static Map<String, Object> dtoSchemaRef(
            @NotNull KekropClass<?> dto,
            @NotNull List<KekropType> typeArguments,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners,
            boolean javaNames) {
        // A generic DTO below itself with ever larger arguments would never end. Judged before the
        // name, which is as deep as the arguments (WEB-HANDLER-SCHEMAS-2).
        if (BodyCheckGenerator.argumentsDepth(typeArguments)
                > BodyCheckGenerator.MAX_TYPE_ARGUMENT_DEPTH) {
            throw new GrowingTypeException(dto.getQName());
        }
        ReadOnlyKekropTypeParameterList declaredParameters = typeParametersOf(dto);
        boolean parameterized = !typeArguments.isEmpty() && !declaredParameters.isEmpty();
        String key;
        String canonicalId;
        Map<String, KekropType> substitution;
        if (parameterized) {
            key = generatedSchemaName(dto, typeArguments);
            canonicalId = canonicalParameterizationId(dto, typeArguments);
            substitution = new LinkedHashMap<>();
            int count = Math.min(declaredParameters.size(), typeArguments.size());
            for (int i = 0; i < count; i++) {
                substitution.put(declaredParameters.get(i).getName(), typeArguments.get(i));
            }
        } else {
            key = dto.getQName();
            canonicalId = key;
            substitution = Map.of();
        }
        // The JSON-mode schema owns the plain key; a multipart-mode schema shares it only while it
        // is identical, and
        // otherwise lives under the key plus "Multipart" (WEB-HANDLER-RECORDS-13). The decision
        // looks at the DTO alone,
        // never at the routes seen so far, so route order and a merge of fragments cannot change
        // the keys. The
        // distinct canonical identity makes a clash with a foreign "<key>Multipart" the usual
        // collision refusal.
        if (javaNames && namesDifferFromJackson(dto, resolver)) {
            key = key + "Multipart";
            canonicalId = canonicalId + "#multipart";
        }

        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("$ref", "#/components/schemas/" + key);
        String existingOwner = schemaOwners.get(key);
        if (existingOwner != null) {
            if (!existingOwner.equals(canonicalId)) {
                throw new RouteTableException(
                        "generated OpenAPI schema name '"
                                + key
                                + "' collides between '"
                                + existingOwner
                                + "' and '"
                                + canonicalId
                                + "' (naming rule) — rename one"
                                + " of the two types, or the type argument producing the clash, so the generated"
                                + " names no longer coincide");
            }
            // Already emitted (or its own build is still in progress higher up this same recursion,
            // the
            // self-reference case) — never a second definition, and never recursed into again.
            return ref;
        }
        schemaOwners.put(key, canonicalId);
        schemas.put(
                key, new LinkedHashMap<>()); // reserved before recursing (the self-reference guard)
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        // A variant record carries its tag property first: a required string restricted to its one
        // tag
        // (WEB-HANDLER-VARIANTS-9). A DTO that is no variant gets nothing here, so its fragment is
        // unchanged.
        UnionSupport.Union owningUnion = UnionSupport.unionOf(dto, resolver);
        UnionSupport.Variant variant = owningUnion == null ? null : owningUnion.variantOf(dto);
        if (owningUnion != null && variant != null) {
            Map<String, Object> tagSchema = new LinkedHashMap<>();
            tagSchema.put("type", "string");
            tagSchema.put("enum", List.of(variant.tag()));
            properties.put(owningUnion.by(), tagSchema);
            required.add(owningUnion.by());
        }
        appendMembers(
                dto,
                javaNames,
                resolver,
                schemas,
                schemaOwners,
                substitution,
                properties,
                required);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            // Never an empty array: OpenAPI 3.0 requires `required` to have at least one entry.
            schema.put("required", required);
        }
        schemas.put(key, schema);
        return ref;
    }

    /**
     * Adds one property per non-static member of {@code dto} to {@code properties}, and the names of the required
     * ones to {@code required}: the member loop that a DTO schema and a refusal schema share, so a refusal
     * component is described exactly as a DTO member is (WEB-HANDLER-OUTCOME-15). A {@code PatchField<T>} member
     * is described as {@code T} made nullable ({@code anyOf} the schema of {@code T} and {@code null}) and is never
     * listed as required (WEB-HANDLER-PATCHFIELD-6); a {@code @Doc} on it describes that {@code anyOf}.
     *
     * @param dto          the DTO or refusal record whose members are described
     * @param javaNames    {@code true} to name a property by its Java name and keep every non-static member,
     *                     {@code false} to use the name Jackson reads the member by and skip an ignored one
     * @param resolver     resolves a qualified type name to its model, {@code null} if unknown
     * @param schemas      the fragment's {@code components/schemas}, extended in place with the member types
     * @param schemaOwners schema key to the canonical identity it came from, extended in place
     * @param substitution the type arguments of a generic {@code dto}, by type-parameter name
     * @param properties   receives one property per member, in declaration order
     * @param required     receives the names of the required members
     * @throws RouteTableException if {@code typeSchema} refuses the schema of a member type
     */
    private static void appendMembers(
            @NotNull KekropClass<?> dto,
            boolean javaNames,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners,
            @NotNull Map<String, KekropType> substitution,
            @NotNull Map<String, Object> properties,
            @NotNull List<String> required) {
        // A member is documented under the name Jackson reads it by, and a @JsonIgnore member not
        // at all, exactly as
        // the body check matches members (WEB-HANDLER-RECORDS-12); a @JsonAlias adds no property.
        String naming = javaNames ? null : JacksonNames.namingStrategyOf(dto);
        for (KekropField field : dto.getFieldMap().values()) {
            if (field.isStatic() || !javaNames && isLeftOut(dto, field, resolver)) {
                continue;
            }
            String jsonName =
                    javaNames
                            ? field.getName()
                            : MemberBinding.jsonNames(dto, field, naming).getFirst();
            boolean patchField = PatchFieldRules.isPatchField(field.getType());
            Map<String, Object> fieldSchema =
                    typeSchema(
                            PatchFieldRules.valueTypeOf(field.getType()),
                            resolver,
                            schemas,
                            schemaOwners,
                            substitution);
            if (patchField) {
                // The member is the schema of T that also accepts null, and is never required
                // (WEB-HANDLER-PATCHFIELD-6).
                fieldSchema = nullable(fieldSchema);
            }
            String fieldDoc = RouteTableBuilder.docTextOf(field.getAnnotationMap());
            if (fieldDoc != null) {
                withDescription(fieldSchema, fieldDoc);
            }
            properties.put(jsonName, fieldSchema);
            if (isRequiredMember(dto, field)) {
                required.add(jsonName);
            }
        }
        if (!javaNames) {
            appendParameterProperties(
                    dto, resolver, schemas, schemaOwners, substitution, properties, required);
        }
    }

    /** The properties only a constructor parameter declares, after the members (WEB-HANDLER-CONSTRUCTORS-2). */
    private static void appendParameterProperties(
            @NotNull KekropClass<?> dto,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners,
            @NotNull Map<String, KekropType> substitution,
            @NotNull Map<String, Object> properties,
            @NotNull List<String> required) {
        for (MemberBinding.ParameterProperty property :
                MemberBinding.parameterProperties(dto, resolver)) {
            String jsonName = property.names().getFirst();
            boolean patchField = PatchFieldRules.isPatchField(property.type());
            KekropType valueType = PatchFieldRules.valueTypeOf(property.type());
            // A PatchField the model carries erased (BYTECODE-GENERICS-12) names no value type.
            Map<String, Object> schema =
                    patchField && valueType == property.type()
                            ? new LinkedHashMap<>()
                            : typeSchema(valueType, resolver, schemas, schemaOwners, substitution);
            properties.put(jsonName, patchField ? nullable(schema) : schema);
            if (property.required()) {
                required.add(jsonName);
            }
        }
    }

    /** The schema that also accepts null (OpenAPI 3.1: anyOf with the null type, a reference included). */
    @NotNull
    private static Map<String, Object> nullable(@NotNull Map<String, Object> schema) {
        Map<String, Object> nullSchema = new LinkedHashMap<>();
        nullSchema.put("type", "null");
        List<Object> alternatives = new ArrayList<>();
        alternatives.add(schema);
        alternatives.add(nullSchema);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("anyOf", alternatives);
        return result;
    }

    /**
     * Emits the body schema of one refusal into {@code schemas} the first time it is reached, and returns a
     * {@code $ref} to it every time (WEB-HANDLER-OUTCOME-15): the properties {@code status}, {@code title},
     * {@code detail} and {@code code}, then one per record component as a DTO member is described, and no
     * {@code errors}. The {@code code} property is restricted to the one code of the refusal, so the codes of a
     * status are collected across the branches of its {@code oneOf}. The key is the qualified name of the record.
     * A record that is also reached as a DTO under that key is a collision, refused like any other.
     *
     * @param refusal      the refusal record with its resolved status and code
     * @param resolver     resolves a qualified type name to its model, {@code null} if unknown
     * @param schemas      the fragment's {@code components/schemas}, extended in place
     * @param schemaOwners schema key to the canonical identity it came from, extended in place
     * @return a {@code $ref} to the schema of the refusal, never {@code null}
     * @throws RouteTableException if the key is already taken by another schema
     */
    @NotNull
    static Map<String, Object> refusalSchemaRef(
            @NotNull OutcomeSupport.Refusal refusal,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas,
            @NotNull Map<String, String> schemaOwners) {
        String key = refusal.qName();
        String canonicalId = key + "#refusal";
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("$ref", "#/components/schemas/" + key);
        String existingOwner = schemaOwners.get(key);
        if (existingOwner != null) {
            if (!existingOwner.equals(canonicalId)) {
                throw new RouteTableException(
                        "generated OpenAPI schema name '"
                                + key
                                + "' collides between '"
                                + existingOwner
                                + "' and '"
                                + canonicalId
                                + "' (refusal body vs DTO) — a record is either"
                                + " a refusal or a DTO of the same document, not both");
            }
            return ref;
        }
        schemaOwners.put(key, canonicalId);
        schemas.put(key, new LinkedHashMap<>());
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new ArrayList<>(PROBLEM_DETAILS_FIELDS);
        properties.put(PROBLEM_DETAILS_FIELDS.get(0), scalarSchema("int", null));
        properties.put(PROBLEM_DETAILS_FIELDS.get(1), scalarSchema("java.lang.String", null));
        properties.put(PROBLEM_DETAILS_FIELDS.get(2), scalarSchema("java.lang.String", null));
        properties.put("code", errorCodeSchema(new TreeSet<>(List.of(refusal.code()))));
        required.add("code");
        appendMembers(
                refusal.type(),
                false,
                resolver,
                schemas,
                schemaOwners,
                Map.of(),
                properties,
                required);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        schemas.put(key, schema);
        return ref;
    }

    /**
     * Whether a member is listed in {@code required}. {@code KekropJson} omits a null member ({@code NON_NULL}),
     * so only a {@code @Nullable} reference member may be absent; a primitive can never be null, and an
     * unannotated reference member is required, exactly the default a parameter gets
     * (WEB-HANDLER-NULLABILITY-1). A {@code PatchField} member is never required.
     *
     * @param dto   the class that declares {@code field}, never {@code null}
     * @param field a non-static member, never {@code null}
     * @return {@code true} when the member is required
     */
    static boolean isRequiredMember(@NotNull KekropClass<?> dto, @NotNull KekropField field) {
        return !PatchFieldRules.isPatchField(field.getType())
                && (isPrimitiveName(field.getType().getName()) || !isNullableMember(dto, field));
    }

    /**
     * Whether a JSON body schema and example leave the member out (WEB-HANDLER-RECORDS-12).
     *
     * @param dto      the class that declares {@code field}, never {@code null}
     * @param field    a non-static member, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return {@code true} for a member that is ignored or that the mapper neither reads nor writes
     */
    static boolean isLeftOut(
            @NotNull KekropClass<?> dto,
            @NotNull KekropField field,
            @NotNull Function<String, KekropClass<?>> resolver) {
        return MemberBinding.isIgnored(dto, field)
                || !MemberBinding.isHandled(dto, field, resolver);
    }

    /**
     * Whether the Java-name schema of {@code dto} differs from its Jackson-name schema: some non-static member is
     * left out of a JSON body or is bound by a name other than its Java name (WEB-HANDLER-RECORDS-13). Decided from the
     * DTO alone, so the key a DTO gets never depends on the routes seen before it.
     *
     * @param dto the DTO to inspect, never {@code null}
     * @return {@code true} when a multipart schema of {@code dto} needs its own key
     */
    private static boolean namesDifferFromJackson(
            @NotNull KekropClass<?> dto, @NotNull Function<String, KekropClass<?>> resolver) {
        String naming = JacksonNames.namingStrategyOf(dto);
        for (KekropField field : dto.getFieldMap().values()) {
            if (!field.isStatic()
                    && (isLeftOut(dto, field, resolver)
                            || !MemberBinding.jsonNames(dto, field, naming)
                                    .getFirst()
                                    .equals(field.getName()))) {
                return true;
            }
        }
        return !MemberBinding.parameterProperties(dto, resolver).isEmpty();
    }

    /**
     * Whether a member of this type can never be {@code null} and so is always required: the eight Java
     * primitives. Shared by the schema's {@code required} list and {@link BodyCheckGenerator}.
     *
     * @param javaTypeName the member type's name as the model spells it, never {@code null}
     * @return {@code true} for {@code boolean}, {@code byte}, {@code short}, {@code char}, {@code int},
     *         {@code long}, {@code float} and {@code double}
     */
    static boolean isPrimitiveName(@NotNull String javaTypeName) {
        return switch (javaTypeName) {
            case "boolean", "byte", "short", "char", "int", "long", "float", "double" -> true;
            default -> false;
        };
    }

    /**
     * A record component's own attribute never carries {@code @Nullable} (the annotation has no
     * {@code RECORD_COMPONENT} target), so for a record the declaration copy javac propagates to the
     * component's accessor method is read as well; a plain class reads the field's own map.
     *
     * @param dto   the class declaring the member, never {@code null}
     * @param field the member, never {@code null}
     * @return {@code true} when the member is declared {@code @Nullable}; a {@code TYPE_USE}-only
     *         {@code @Nullable} is invisible to the model and counts as absent (WEB-HANDLER-NULLABILITY-3)
     */
    static boolean isNullableMember(@NotNull KekropClass<?> dto, @NotNull KekropField field) {
        return isNullableMember(dto, field.getName(), field.getAnnotationMap());
    }

    /**
     * The same rule for a member known only by name and own annotation map (a record component is not a
     * {@link KekropField}); the one shared copy of WEB-HANDLER-NULLABILITY-4, also used by the multipart binding.
     *
     * @param dto            the class declaring the member, never {@code null}
     * @param memberName     the member's Java name, never {@code null}
     * @param ownAnnotations the annotations on the member itself (field or record component), never {@code null}
     * @return {@code true} when the member is declared {@code @Nullable}, on itself or, for a record, on its
     *         accessor
     */
    static boolean isNullableMember(
            @NotNull KekropClass<?> dto,
            @NotNull String memberName,
            @NotNull ReadOnlyKekropAnnotationMap ownAnnotations) {
        if (isNullableAnnotated(ownAnnotations)) {
            return true;
        }
        if (dto instanceof KekropRecord) {
            for (Object method : dto.getDeclaredMethods()) {
                if (method instanceof KekropPlainMethod plain
                        && plain.getName().equals(memberName)
                        && plain.getParameterList().isEmpty()
                        && isNullableAnnotated(plain.getAnnotationMap())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Declaration-annotation {@code @Nullable} only; a TYPE_USE-only one stays invisible (WEB-HANDLER-NULLABILITY-3). */
    private static boolean isNullableAnnotated(@NotNull ReadOnlyKekropAnnotationMap map) {
        for (KekropComplexType type : map.keySet()) {
            if (type.getName().equals("org.jetbrains.annotations.Nullable")) {
                return true;
            }
        }
        return false;
    }

    /**
     * The class kinds this generator's schema derivation treats as an object DTO — a plain class's own
     * declared fields, or a record's own components ("recognise {@link KekropRecord}
     * neighbours wherever plain classes are recognised") — never an enum (a plain string via {@link
     * #enumSchema}), an interface, or an annotation type. It is the one gate of the schema derivation, so a
     * caller that passes it never needs its own subtype check afterward — {@link #dtoSchemaRef} accepts the
     * widened {@link KekropClass}{@code <?>} directly. {@link BodyCheckGenerator} uses the same gate.
     *
     * <p>A class of the JDK is never a DTO, though the engine resolves it from the classpath: the mapper binds
     * it by its own rule, not by its fields (WEB-HANDLER-BODYTYPES-8).
     *
     * @param resolved the resolved class, or {@code null} when the name could not be resolved
     * @return {@code true} for a plain class or a record outside the JDK; {@code false} for {@code null} and any
     *         other kind
     */
    static boolean isDtoLike(@Nullable KekropClass<?> resolved) {
        return (resolved instanceof KekropPlainClass || resolved instanceof KekropRecord)
                && !isJdkName(resolved.getQName());
    }

    /**
     * Whether the name is in a package of the JDK.
     *
     * @param qName a qualified type name, never {@code null}
     * @return {@code true} for a {@code java.}, {@code javax.} or {@code jdk.} name
     */
    static boolean isJdkName(@NotNull String qName) {
        return qName.startsWith("java.") || qName.startsWith("javax.") || qName.startsWith("jdk.");
    }

    /** The JDK value types the mapper reads and writes as text (WEB-HANDLER-BODYTYPES-10). */
    private static final Set<String> TEXT_VALUE_TYPES =
            Set.of(
                    "java.util.UUID",
                    "java.net.URI",
                    "java.util.Locale",
                    "java.util.Currency",
                    "java.util.Date");

    @NotNull
    private static Map<String, Object> textSchema() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        return schema;
    }

    /**
     * {@code dto}'s own declared type parameters — {@link KekropPlainClass#getTypeParameterList()}
     * or {@link KekropRecord#getTypeParameterList()}, whichever {@code dto} actually is; the two accessors
     * are structurally identical but share no common supertype in the model, so {@link #dtoSchemaRef}
     * reads through this one reconciliation point instead of repeating the {@code instanceof} pair
     * itself. Unreachable for any OTHER {@link KekropClass} kind in practice — every caller of this
     * method already passed {@code dto} through {@link #isDtoLike} first — so the fallback below is the
     * honest empty list (WEB-HANDLER-ROUTETABLE-3's own "contributes nothing further, never a guess" rule), never an
     * exception.
     *
     * @param dto the class to read, never {@code null}
     * @return the declared type parameters, in order; empty for a non-generic class; never {@code null}
     */
    @NotNull
    static ReadOnlyKekropTypeParameterList typeParametersOf(@NotNull KekropClass<?> dto) {
        return switch (dto) {
            case KekropPlainClass plain -> plain.getTypeParameterList();
            case KekropRecord record -> record.getTypeParameterList();
            default -> ReadOnlyKekropTypeParameterList.empty();
        };
    }

    /** {@code KekropPage<UserResponse>} -&gt; {@code "UserResponsePage"} (naming rule — see
     * {@link #dtoSchemaRef}'s own javadoc for the full rule and its worked examples). Each top-level
     * argument contributes {@link #argumentNameComponent}, never a bare {@code argument.getName()} — a
     * TYPE ARGUMENT that is itself parameterized (e.g. {@code List<UserResponse>}) carries its OWN
     * arguments recursively into the generated name the identical way, so {@code
     * KekropPage<List<UserResponse>>} and {@code KekropPage<List<OrderResponse>>} generate distinct
     * names ({@code UserResponseListPage}/{@code OrderResponseListPage}) instead of both collapsing to
     * the erased {@code "java.util.List"}. */
    @NotNull
    private static String generatedSchemaName(
            @NotNull KekropClass<?> dto, @NotNull List<KekropType> typeArguments) {
        StringBuilder name = new StringBuilder();
        for (KekropType argument : typeArguments) {
            name.append(argumentNameComponent(argument));
        }
        String rawSimpleName = simpleName(dto.getQName());
        String kekropPrefix = "Kekrop";
        if (rawSimpleName.startsWith(kekropPrefix)) {
            rawSimpleName = rawSimpleName.substring(kekropPrefix.length());
        }
        return name.append(rawSimpleName).toString();
    }

    /** One type argument's own contribution to {@link #generatedSchemaName} — its plain simple name, or,
     * when it is ITSELF parameterized, every one of its own arguments' components (recursively) followed
     * by its own simple name — the identical rule {@link #generatedSchemaName} applies at the top level,
     * applied one level (or more) deeper, so a doubly-nested generic argument is never flattened to its
     * own bare erased name either. */
    @NotNull
    private static String argumentNameComponent(@NotNull KekropType type) {
        if (type instanceof KekropComplexType complex && !complex.getArgumentList().isEmpty()) {
            StringBuilder component = new StringBuilder();
            for (KekropTypeArgument nested : complex.getArgumentList()) {
                component.append(argumentNameComponent(nested.getType()));
            }
            return component.append(simpleName(complex.getName())).toString();
        }
        return simpleName(type.getName());
    }

    /** The canonical identity a generated schema name (see {@link #generatedSchemaName}) was produced
     * from — {@code dto}'s own FQN plus its grounded argument identities (see {@link #canonicalTypeId},
     * RECURSIVE into each argument's own argument list), in order — never
     * itself rendered into the document; only ever compared for equality by {@link #dtoSchemaRef}'s own
     * collision check. */
    @NotNull
    private static String canonicalParameterizationId(
            @NotNull KekropClass<?> dto, @NotNull List<KekropType> typeArguments) {
        StringBuilder id = new StringBuilder(dto.getQName()).append('<');
        for (int i = 0; i < typeArguments.size(); i++) {
            if (i > 0) {
                id.append(',');
            }
            id.append(canonicalTypeId(typeArguments.get(i)));
        }
        return id.append('>').toString();
    }

    /** {@code type}'s own canonical, argument-list-inclusive identity string — {@code type.getName()}
     * for a leaf, or {@code "<name><arg1,arg2,...>"} recursively when {@code type} itself carries type
     * arguments — so two DIFFERENT parameterized arguments (e.g. {@code List<UserResponse>} vs. {@code
     * List<OrderResponse>}) are never conflated into the identical, argument-blind {@code "java.util.List"}
     * a bare {@code getName()} would have produced. Mirrors {@link
     * #argumentNameComponent}'s own recursive shape, for the same reason, on the identity side rather
     * than the display-name side. Package-private for {@link BodyCheckGenerator}, which keys its generated
     * check methods by it.
     *
     * @param type the type to identify, never {@code null}
     * @return the identity string, never {@code null} */
    @NotNull
    static String canonicalTypeId(@NotNull KekropType type) {
        if (type instanceof KekropComplexType complex && !complex.getArgumentList().isEmpty()) {
            StringBuilder id = new StringBuilder(complex.getName()).append('<');
            for (int i = 0; i < complex.getArgumentList().size(); i++) {
                if (i > 0) {
                    id.append(',');
                }
                id.append(canonicalTypeId(complex.getArgumentList().get(i).getType()));
            }
            return id.append('>').toString();
        }
        return type.getName();
    }

    /**
     * Attaches {@code doc} to {@code schema} as its own {@code description} — except when {@code
     * schema} is itself a bare {@code $ref} (a field whose declared type is another DTO), where OpenAPI
     * treats a sibling key beside {@code $ref} as ignored rather than merged; wrapping the reference in
     * {@code allOf} is the standard idiom for attaching a description to a reference without that loss.
     */
    private static void withDescription(@NotNull Map<String, Object> schema, @NotNull String doc) {
        if (schema.containsKey("$ref") && schema.size() == 1) {
            Map<String, Object> ref = new LinkedHashMap<>(schema);
            schema.clear();
            schema.put("allOf", List.of(ref));
            schema.put("description", doc);
        } else {
            schema.put("description", doc);
        }
    }

    /**
     * Package-private entry point of {@code SocketAsyncApiGenerator} for a message payload — a
     * {@code List<T>} unwrap plus a non-generic (or raw) DTO/scalar/enum resolution, with no cross-call
     * schema-name collision tracking of its own (a fresh, throwaway owners map every call) and no enclosing
     * generic parameterization context. {@link #typeSchema(KekropType, Function, Map, Map, Map)} is the
     * widening this delegates to, so a message DTO schema gets the same generic-DTO naming and the same
     * {@code required} list as an OpenAPI schema (see {@link #dtoSchemaRef}), without this generator's
     * collision tracking across the whole fragment.
     *
     * @param type     the payload type, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param schemas  the document's {@code components/schemas}, to which the DTO schemas reached are added,
     *                 never {@code null}
     * @return the payload schema, a {@code $ref} for a DTO, never {@code null}
     */
    @NotNull
    static Map<String, Object> kekropTypeSchema(
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas) {
        return typeSchema(type, resolver, schemas, new HashMap<>(), Map.of());
    }

    /**
     * A DTO whose type arguments grow with every level. The recursion that finds it knows no route, so the
     * generator that does turns it into the build error ({@link #at}).
     */
    static final class GrowingTypeException extends RuntimeException {

        @java.io.Serial private static final long serialVersionUID = 1L;

        private final @NotNull String type;

        private GrowingTypeException(@NotNull String type) {
            super(type);
            this.type = type;
        }

        /** The build error at the route or socket callback {@code site} (WEB-HANDLER-SCHEMAS-2). */
        @NotNull
        RouteTableException at(@NotNull String site) {
            return new RouteTableException(
                    site
                            + ": the type "
                            + type
                            + ": its type arguments grow with every level (nested deeper than "
                            + BodyCheckGenerator.MAX_TYPE_ARGUMENT_DEPTH
                            + "), so it has no finite set of schemas; break the cycle"
                            + " (WEB-HANDLER-SCHEMAS-2)",
                    this);
        }
    }

    // === specimen (the @Example-assembled object, shared by request and response)
    // ====================

    /**
     * The example of a type ({@link ExampleAssembler#assemble}).
     *
     * @param type      the body or payload type, never {@code null}
     * @param resolver  resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param javaNames {@code true} to key the members of this DTO by their Java names (a multipart body)
     * @return the example, or {@code null} when the type has none
     * @throws RouteTableException if an {@code @Example} does not parse into its member's type
     */
    @Nullable
    static Object specimenForType(
            @NotNull KekropType type,
            @NotNull Function<String, KekropClass<?>> resolver,
            boolean javaNames) {
        return ExampleAssembler.assemble(type, resolver, javaNames);
    }

    /** The {@code @Example} of a member, or {@code null}. */
    @Nullable
    static KekropAnnotation exampleOf(@NotNull KekropField field) {
        return findAnnotation(field.getAnnotationMap(), EXAMPLE);
    }

    /**
     * Parses {@code raw} against {@code field}'s own declared type ("{@code @Example} is
     * build-checked exactly like {@code @Query(def = ...)}" — {@code @Example}'s own javadoc: "an
     * unparseable value is a build error"). Every recognized scalar and an enum constant name are
     * legal; anything else — a nested object, a collection, or an unresolvable type — cannot honestly
     * carry a single-string example and is rejected the same way.
     */
    @NotNull
    static Object exampleLiteral(
            @NotNull KekropField field,
            @NotNull KekropType type,
            @NotNull KekropAnnotation example,
            @NotNull Function<String, KekropClass<?>> resolver) {
        String raw = readStringParam(example);
        String typeName = type.getName();
        try {
            return parseExampleValue(type, raw, resolver);
        } catch (RuntimeException e) {
            throw new RouteTableException(
                    "field "
                            + field.getName()
                            + " (declared type '"
                            + typeName
                            + "'): @Example(\""
                            + raw
                            + "\") does not parse into its own type",
                    e);
        }
    }

    /**
     * The one parser behind {@code @Example} and {@code @ResponseHeader(example)}.
     *
     * @param type     the declared type the text must parse into: a scalar or an enum, never {@code null}
     * @param raw      the example text, never {@code null}
     * @param resolver resolves an enum type by qualified name, never {@code null}
     * @return the value to render: a number or boolean for those types, the raw text for a string or a
     *         date/time, the literal text for an enum; never {@code null}
     * @throws NumberFormatException    if a numeric or boolean type does not accept {@code raw}
     * @throws java.time.format.DateTimeParseException if {@code raw} is no ISO {@code LocalDate} or {@code Instant}
     * @throws IllegalArgumentException if {@code type} is an enum none of whose codes equals {@code raw}
     *                                  (the Java name of a constant whose code differs does not count,
     *                                  WEB-HANDLER-OPENAPI-4), or a type that supports no example
     * @throws RouteTableException      if {@code type} is an enum with a blank or duplicate code
     *                                  (WEB-HANDLER-ENUMCODE-2)
     */
    @NotNull
    private static Object parseExampleValue(
            @NotNull KekropType type,
            @NotNull String raw,
            @NotNull Function<String, KekropClass<?>> resolver) {
        return switch (type.getName()) {
            case "int", "java.lang.Integer" -> Integer.parseInt(raw);
            case "long", "java.lang.Long" -> Long.parseLong(raw);
            case "double", "java.lang.Double" -> Double.parseDouble(raw);
            case "float", "java.lang.Float" -> Float.parseFloat(raw);
            case "boolean", "java.lang.Boolean" -> parseBoolean(raw);
            case "java.lang.String" -> raw;
            case "java.math.BigDecimal" -> new BigDecimal(raw);
            case "java.time.LocalDate" -> keepRawIfParsed(java.time.LocalDate.parse(raw), raw);
            case "java.time.Instant" -> keepRawIfParsed(java.time.Instant.parse(raw), raw);
            default -> enumLiteral(type, raw, resolver);
        };
    }

    /**
     * Returns {@code raw} unchanged: a date/time example stays in its ISO text form in the specimen.
     * The {@code parsed} argument is the result of the validating parse, which has already thrown
     * for a bad value before this method is reached; it exists only so that result is consumed.
     *
     * @param parsed the result of parsing {@code raw}, never {@code null}
     * @param raw    the example text, never {@code null}
     * @return {@code raw}, never {@code null}
     */
    @NotNull
    private static String keepRawIfParsed(@NotNull Object parsed, @NotNull String raw) {
        Objects.requireNonNull(parsed, "parsed example value");
        return raw;
    }

    private static boolean parseBoolean(@NotNull String raw) {
        if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw)) {
            throw new NumberFormatException(raw);
        }
        return Boolean.parseBoolean(raw);
    }

    /** The {@code @Example} text of an enum-typed member, accepted only when it is a code of the enum. */
    @NotNull
    private static String enumLiteral(
            @NotNull KekropType type,
            @NotNull String raw,
            @NotNull Function<String, KekropClass<?>> resolver) {
        if (resolver.apply(type.getName()) instanceof KekropEnum enumClass) {
            // Checked against the codes (WEB-HANDLER-OPENAPI-4): the Java name of a constant whose
            // code
            // differs is refused.
            List<String> codes = EnumCodes.codesOf(enumClass);
            if (codes.contains(raw)) {
                return raw;
            }
            throw new IllegalArgumentException(
                    "'"
                            + raw
                            + "' is not a code of enum '"
                            + type.getName()
                            + "', legal codes: "
                            + codes);
        }
        throw new IllegalArgumentException(
                "type '" + type.getName() + "' does not support @Example");
    }

    // === @ResponseHeader (WEB-DOC-16, WEB-HANDLER-OPENAPI-13..18)
    // ======================================

    /** One validated {@code @ResponseHeader} declaration. */
    private record HeaderDecl(
            @NotNull String name,
            @NotNull String doc,
            @NotNull KekropType type,
            boolean required,
            @NotNull String example) {}

    /**
     * Refuses a {@code @ResponseHeader} on the controller type or on a controller method that is no route
     * (WEB-HANDLER-OPENAPI-18): the generator reads headers only from a route method and from an exception
     * class, so a header anywhere else would be silently undocumented. An exception class no route lists
     * is deliberately not checked here.
     */
    private static void checkNoMisplacedResponseHeaders(@NotNull KekropPlainClass controller) {
        if (hasResponseHeader(controller.getAnnotationMap())) {
            throw new RouteTableException(
                    "class "
                            + controller.getQName()
                            + ": @ResponseHeader on a controller type is never read, so it would be undocumented;"
                            + " declare it on a route method or on an exception class");
        }
        for (KekropPlainMethod method : controller.getDeclaredMethods()) {
            if (hasResponseHeader(method.getAnnotationMap()) && !isRoute(method)) {
                throw new RouteTableException(
                        "method "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "(): @ResponseHeader on a method that is not a route is never read, so it would be"
                                + " undocumented");
            }
        }
    }

    private static boolean hasResponseHeader(@NotNull ReadOnlyKekropAnnotationMap map) {
        return findAnnotation(map, RESPONSE_HEADER) != null
                || findAnnotation(map, RESPONSE_HEADERS) != null;
    }

    /** A route carries at least one occurrence of any verb annotation, plain or in its container. */
    private static boolean isRoute(@NotNull KekropPlainMethod method) {
        for (HttpVerb verb : HttpVerb.values()) {
            if (!RouteTableBuilder.verbOccurrences(method, verb).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The Header Objects of a route method's success response. Refuses a {@code @ResponseHeader} on a
     * method that does not return {@code Response<T>}, since only a {@code Response} can set a header.
     *
     * <p>Also reads the header declarations of every listed throwable, so a bad declaration fails the
     * build even when its status is never documented.
     *
     * @param throwableQNames the route's declared throwable types ({@link
     *                        RouteTableBuilder#declaredThrowableQNames}), never {@code null}
     * @return the Header Objects keyed by header name, never {@code null}, empty when the method declares
     *         no {@code @ResponseHeader}
     * @throws RouteTableException if a throwable declares headers but is no {@code KekropWebException}, a
     *                             header declaration is malformed, or the method does not return
     *                             {@code Response<T>}
     */
    @NotNull
    private static Map<String, Object> routeHeaderObjects(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull List<String> throwableQNames,
            @NotNull Function<String, KekropClass<?>> resolver) {
        // Every listed exception is read up front so a bad declaration fails the build even when
        // its
        // status is never documented (e.g. an exception that is no KekropWebException).
        for (String qName : throwableQNames) {
            exceptionHeaders(qName, resolver);
        }
        String site = "route " + controller.getQName() + "#" + method.getName() + "()";
        Map<String, HeaderDecl> declared =
                readHeaderDeclarations(method.getAnnotationMap(), site, resolver);
        if (declared.isEmpty()) {
            return Map.of();
        }
        KekropType returnType = method.getReturnType().getType();
        if (!(returnType instanceof KekropComplexType complex)
                || !RESPONSE.equals(complex.getName())
                        && !OutcomeSupport.OUTCOME_QNAME.equals(complex.getName())) {
            throw new RouteTableException(
                    site
                            + ": @ResponseHeader needs a return type of Response<T> or Outcome<T, R>, since only a"
                            + " Response can set a header, but it returns '"
                            + returnType.getName()
                            + "'");
        }
        Map<String, Object> objects = new LinkedHashMap<>();
        for (HeaderDecl decl : declared.values()) {
            objects.put(decl.name(), headerObject(decl, decl.required(), resolver));
        }
        return objects;
    }

    /**
     * The Header Objects of the error response for {@code status}: the declarations of every exception the
     * operation lists that resolves to that status, united by name. A header not declared by every one of
     * them is {@code required: false}; the same name with different types across them is refused.
     *
     * @param status          the error status being documented
     * @param throwableQNames the route's declared throwable types ({@link
     *                        RouteTableBuilder#declaredThrowableQNames}), never {@code null}; only those
     *                        resolving to {@code status} count
     * @return the Header Objects keyed by header name, never {@code null}, empty when none is declared
     * @throws RouteTableException if two exceptions of the status declare the same header name with
     *                             different types, or an exception's header declaration is invalid
     */
    @NotNull
    private static Map<String, Object> exceptionHeaderObjects(
            int status,
            @NotNull List<String> throwableQNames,
            @NotNull Function<String, KekropClass<?>> resolver) {
        // Declaration per lower-cased name, how many of the status's exceptions declare it, and the
        // first one.
        Map<String, HeaderDecl> united = new LinkedHashMap<>();
        Map<String, Integer> declaredBy = new HashMap<>();
        // AND of every declaration's own required flag, so the result never depends on throws
        // order.
        Map<String, Boolean> allRequired = new HashMap<>();
        Map<String, String> firstOwner = new HashMap<>();
        int exceptionCount = 0;
        for (String qName : throwableQNames) {
            if (!resolvesToStatus(qName, status, resolver)) {
                continue;
            }
            exceptionCount++;
            for (HeaderDecl decl : exceptionHeaders(qName, resolver).values()) {
                String key = decl.name().toLowerCase(Locale.ROOT);
                HeaderDecl first = united.get(key);
                if (first == null) {
                    united.put(key, decl);
                    firstOwner.put(key, qName);
                } else if (!first.type().getName().equals(decl.type().getName())) {
                    throw new RouteTableException(
                            "exceptions "
                                    + firstOwner.get(key)
                                    + " and "
                                    + qName
                                    + " both map to status "
                                    + status
                                    + " but declare @ResponseHeader name '"
                                    + decl.name()
                                    + "' with different types ('"
                                    + first.type().getName()
                                    + "' and '"
                                    + decl.type().getName()
                                    + "')");
                }
                declaredBy.merge(key, 1, Integer::sum);
                allRequired.merge(key, decl.required(), Boolean::logicalAnd);
            }
        }
        Map<String, Object> objects = new LinkedHashMap<>();
        for (Map.Entry<String, HeaderDecl> entry : united.entrySet()) {
            HeaderDecl decl = entry.getValue();
            boolean everyone = declaredBy.get(entry.getKey()) == exceptionCount;
            objects.put(
                    decl.name(),
                    headerObject(decl, allRequired.get(entry.getKey()) && everyone, resolver));
        }
        return objects;
    }

    /** The same status test {@link #resolveResponseErrorCodes} applies, including the effective-500 case. */
    private static boolean resolvesToStatus(
            @NotNull String qName, int status, @NotNull Function<String, KekropClass<?>> resolver) {
        Integer mapped = RouteTableBuilder.resolveStatusCode(qName, resolver, new HashSet<>());
        if (status == 500) {
            return (mapped == null || mapped == 500)
                    && RouteTableBuilder.isSubtypeOf(
                            qName, DispatcherGenerator.KEKROP_WEB_EXCEPTION_QNAME, resolver);
        }
        return mapped != null && mapped == status;
    }

    /**
     * The declarations of {@code qName} and its superclass chain, a subclass's declaration winning over an
     * ancestor's of the same name. Refuses declarations on a class that is no {@code KekropWebException}:
     * the dispatcher copies headers only from that type.
     */
    @NotNull
    private static Map<String, HeaderDecl> exceptionHeaders(
            @NotNull String qName, @NotNull Function<String, KekropClass<?>> resolver) {
        Map<String, HeaderDecl> collected = new LinkedHashMap<>();
        Set<String> visited = new HashSet<>();
        String current = qName;
        while (current != null && visited.add(current)) {
            KekropClass<?> clazz = resolver.apply(current);
            if (clazz == null) {
                break;
            }
            Map<String, HeaderDecl> own =
                    readHeaderDeclarations(clazz.getAnnotationMap(), "class " + current, resolver);
            if (!own.isEmpty()
                    && !RouteTableBuilder.isSubtypeOf(
                            qName, DispatcherGenerator.KEKROP_WEB_EXCEPTION_QNAME, resolver)) {
                throw new RouteTableException(
                        "class "
                                + current
                                + ": @ResponseHeader name '"
                                + own.values().iterator().next().name()
                                + "' is declared on a class that is not a subtype of "
                                + DispatcherGenerator.KEKROP_WEB_EXCEPTION_QNAME
                                + ", so its headers are never sent");
            }
            for (Map.Entry<String, HeaderDecl> entry : own.entrySet()) {
                collected.putIfAbsent(entry.getKey(), entry.getValue());
            }
            KekropComplexType superType =
                    clazz instanceof KekropPlainClass plain ? plain.getSuperClassType() : null;
            current = superType == null ? null : superType.getName();
        }
        return collected;
    }

    /**
     * Reads and validates every {@code @ResponseHeader} on one element, plain or in its container, keyed by
     * lower-cased name in declaration order.
     */
    @NotNull
    private static Map<String, HeaderDecl> readHeaderDeclarations(
            @NotNull ReadOnlyKekropAnnotationMap map,
            @NotNull String site,
            @NotNull Function<String, KekropClass<?>> resolver) {
        List<KekropAnnotation> annotations = new ArrayList<>();
        KekropAnnotation single = findAnnotation(map, RESPONSE_HEADER);
        if (single != null) {
            annotations.add(single);
        }
        KekropAnnotation container = findAnnotation(map, RESPONSE_HEADERS);
        if (container != null) {
            KekropAnnotationParameter values = container.getValues().get("value");
            if (values != null) {
                for (Object nested : values.getValues()) {
                    if (nested instanceof KekropAnnotation one) {
                        annotations.add(one);
                    }
                }
            }
        }
        Map<String, HeaderDecl> declared = new LinkedHashMap<>();
        for (KekropAnnotation annotation : annotations) {
            HeaderDecl decl = readHeaderDeclaration(annotation, site, resolver);
            if (declared.putIfAbsent(decl.name().toLowerCase(Locale.ROOT), decl) != null) {
                throw new RouteTableException(
                        site
                                + ": @ResponseHeader name '"
                                + decl.name()
                                + "' is declared twice (header names compare ignoring case)");
            }
        }
        return declared;
    }

    @NotNull
    private static HeaderDecl readHeaderDeclaration(
            @NotNull KekropAnnotation annotation,
            @NotNull String site,
            @NotNull Function<String, KekropClass<?>> resolver) {
        String name = headerString(annotation, "name");
        if (!HEADER_NAME_PATTERN.matcher(name).matches()) {
            throw new RouteTableException(
                    site + ": @ResponseHeader name '" + name + "' is not an RFC 7230 token");
        }
        if ("content-type".equalsIgnoreCase(name)) {
            throw new RouteTableException(
                    site
                            + ": @ResponseHeader name '"
                            + name
                            + "' is refused, OpenAPI ignores a Content-Type response header");
        }
        KekropAnnotationParameter typeParam = annotation.getValues().get("type");
        KekropType type =
                typeParam != null && typeParam.getValue() instanceof KekropType declaredType
                        ? declaredType
                        : new KekropComplexTypeBuilder().withQName("java.lang.String").build();
        if (!isKnownScalar(type.getName())
                && !(resolver.apply(type.getName()) instanceof KekropEnum)) {
            throw new RouteTableException(
                    site
                            + ": @ResponseHeader name '"
                            + name
                            + "' type '"
                            + type.getName()
                            + "' is neither a scalar nor an enum");
        }
        KekropAnnotationParameter requiredParam = annotation.getValues().get("required");
        boolean required =
                requiredParam == null
                        || !(requiredParam.getValue() instanceof Boolean flag)
                        || flag;
        String example = headerString(annotation, "example");
        if (!example.isEmpty()) {
            try {
                parseExampleValue(type, example, resolver);
            } catch (RuntimeException e) {
                throw new RouteTableException(
                        site
                                + ": @ResponseHeader name '"
                                + name
                                + "' example '"
                                + example
                                + "' does not parse as type '"
                                + type.getName()
                                + "'",
                        e);
            }
        }
        return new HeaderDecl(name, headerString(annotation, "doc"), type, required, example);
    }

    @NotNull
    private static String headerString(@NotNull KekropAnnotation annotation, @NotNull String key) {
        KekropAnnotationParameter param = annotation.getValues().get(key);
        return param != null && param.getValue() instanceof String s ? s : "";
    }

    @NotNull
    private static Map<String, Object> headerObject(
            @NotNull HeaderDecl decl,
            boolean required,
            @NotNull Function<String, KekropClass<?>> resolver) {
        Map<String, Object> header = new LinkedHashMap<>();
        if (!decl.doc().isEmpty()) {
            header.put("description", decl.doc());
        }
        header.put("required", required);
        header.put("schema", scalarSchema(decl.type().getName(), resolver));
        if (!decl.example().isEmpty()) {
            header.put("example", parseExampleValue(decl.type(), decl.example(), resolver));
        }
        return header;
    }

    // === misc
    // =========================================================================================

    /** Package-private ({@code DispatcherGenerator}) — reused, not re-derived: the same
     * "an unresolvable neighbor contributes nothing further, never a guess" rule (WEB-HANDLER-ROUTETABLE-3) applies there
     * too. */
    @Nullable
    static KekropClass<?> resolveOrNull(@NotNull Context ctx, @NotNull String qName) {
        try {
            return ctx.neighbor(qName);
        } catch (EngineException e) {
            return null;
        }
    }

    @NotNull
    private static String fragmentPath(@NotNull String controllerQName, @NotNull HttpVerb verb) {
        return RESOURCE_PREFIX
                + controllerQName.replace('.', '/')
                + "."
                + verb.name().toLowerCase(Locale.ROOT)
                + ".json";
    }

    @NotNull
    static String simpleName(@NotNull String qName) {
        int dot = qName.lastIndexOf('.');
        return dot < 0 ? qName : qName.substring(dot + 1);
    }

    /** Mirrors {@code RouteTableBuilder}'s own {@code validateParsableDefault}'s parse choice — {@code
     * def} is already build-time validated by the time a {@link RouteParameter} carries it. */
    @NotNull
    private static Object literalFor(@NotNull String javaTypeName, @NotNull String raw) {
        return switch (javaTypeName) {
            case "int", "java.lang.Integer" -> Integer.parseInt(raw);
            case "long", "java.lang.Long" -> Long.parseLong(raw);
            case "boolean", "java.lang.Boolean" -> Boolean.parseBoolean(raw);
            case "java.math.BigDecimal" -> new BigDecimal(raw);
            default -> raw;
        };
    }

    private static boolean hasBodyAnnotation(@NotNull ReadOnlyKekropAnnotationMap map) {
        return findAnnotation(map, BODY) != null;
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
    private static String readStringParam(@NotNull KekropAnnotation annotation) {
        KekropAnnotationParameter param = annotation.getValues().get("value");
        if (param == null) {
            return "";
        }
        Object value = param.getValue();
        return value instanceof String s ? s : "";
    }
}

package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Recognises and validates the refusal set of a route that returns {@code Outcome<T, R>}
 * (WEB-HANDLER-OUTCOME-1 to -12, -18): the one place that reads the refusal types from the model, so the route
 * table, the dispatcher generator and the OpenAPI generator agree on the set and a malformed one fails the build the same way
 * wherever it is first met, before anything is written.
 *
 * <p>Every refusal of the build is a {@link RouteTableException} naming the route, the type at fault and the rule.
 * Stateless and thread-safe.
 */
final class OutcomeSupport {

    static final String OUTCOME_QNAME = "org.kekrop.web.Outcome";

    /** The members of the problem body that a refusal record's components follow (WEB-HANDLER-OUTCOME-8). */
    private static final Set<String> RESERVED_COMPONENTS =
            Set.of("status", "title", "detail", "code", "errors");

    private OutcomeSupport() {}

    /**
     * One refusal type of a route, resolved at build time.
     *
     * @param type   the refusal record
     * @param status the status of its {@code @StatusCode}, within {@code 400..499}
     * @param code   its explicit, UPPER_SNAKE {@code @ErrorCode}
     */
    record Refusal(@NotNull KekropRecord type, int status, @NotNull String code) {

        @NotNull
        String qName() {
            return type.getQName();
        }
    }

    /** Whether the declared return type of {@code method} is {@code Outcome<T, R>}. */
    static boolean isOutcome(@NotNull KekropPlainMethod method) {
        return method.getReturnType().getType() instanceof KekropComplexType complex
                && OUTCOME_QNAME.equals(complex.getName());
    }

    /**
     * Resolves and validates the refusals of {@code method}: the refusal set of its {@code Outcome<T, R>}
     * (WEB-HANDLER-OUTCOME-1), each with the status and the code it answers with (WEB-HANDLER-OUTCOME-4). A route
     * that does not return {@code Outcome} has none. Every caller runs it, so the first malformed set fails the
     * build before any dispatcher or document is written, whichever generator meets the route first.
     *
     * @param controller       the controller declaring the route, for the error site
     * @param method           the route method
     * @param parameters       the route's parameters, which decide the framework codes the code-clash check reserves
     * @param interceptors     the interceptors applied to the route, whose declared throwables count as thrown types
     * @param idempotent       the route's {@code @Idempotent} settings, {@code null} when it is not idempotent
     * @param baseFailureCodes the failure-code set of the route without its refusals, as {@link
     *                         RouteTableBuilder#resolveFailureCodes} returns it
     * @param resolver         resolves a qualified type name to its model, {@code null} if unknown
     * @return the refusals in the order the permits of {@code R} list them, never {@code null}, empty for a route
     *         that does not return {@code Outcome}; immutable
     * @throws RouteTableException on the first rule of WEB-HANDLER-OUTCOME-2, -6, -7, -8, -9, -10 or -18 that is broken
     */
    @NotNull
    static List<Refusal> refusalsOf(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull List<RouteParameter> parameters,
            @NotNull List<RouteTableBuilder.InterceptorApplication> interceptors,
            @Nullable RouteTableBuilder.IdempotentRoute idempotent,
            @NotNull SortedSet<Integer> baseFailureCodes,
            @NotNull Function<String, KekropClass<?>> resolver) {
        if (!isOutcome(method)) {
            return List.of();
        }
        String site = RouteTableBuilder.routeSite(controller, method);
        KekropComplexType outcome = (KekropComplexType) method.getReturnType().getType();
        KekropType refusalType = outcome.getArgumentList().get(1).getType();

        Map<String, KekropRecord> records = new LinkedHashMap<>();
        collect(site, refusalType.getName(), null, resolver, records, new HashSet<>());

        List<Refusal> refusals = new ArrayList<>();
        Map<String, Refusal> byCode = new LinkedHashMap<>();
        for (KekropRecord record : records.values()) {
            Refusal refusal = resolveOne(site, record, resolver);
            Refusal earlier = byCode.putIfAbsent(refusal.code(), refusal);
            if (earlier != null) {
                throw new RouteTableException(
                        site
                                + ": the refusal types '"
                                + earlier.qName()
                                + "' and '"
                                + refusal.qName()
                                + "' both answer the error code '"
                                + refusal.code()
                                + "'; two refusals"
                                + " of one route must have different error codes (WEB-HANDLER-OUTCOME-10)");
            }
            refusals.add(refusal);
        }

        // A code names one body shape and one storage behaviour: the whole failure-code set of the
        // route is
        // reserved, whatever the status (WEB-HANDLER-OUTCOME-9).
        SortedSet<String> reserved =
                OpenApiFragmentGenerator.failureErrorCodes(
                        method,
                        parameters,
                        baseFailureCodes,
                        RouteTableBuilder.declaredThrowableQNames(method, interceptors),
                        idempotent,
                        resolver);
        for (Refusal refusal : refusals) {
            if (reserved.contains(refusal.code())) {
                throw new RouteTableException(
                        site
                                + ": the refusal type '"
                                + refusal.qName()
                                + "' answers the"
                                + " error code '"
                                + refusal.code()
                                + "', which is also a code of the failure-code set of"
                                + " this route (a thrown type, the framework or the idempotency handling); a code must"
                                + " name one body shape (WEB-HANDLER-OUTCOME-9)");
            }
        }
        return List.copyOf(refusals);
    }

    /**
     * Adds the records reachable from {@code qName}: the record itself, or those a sealed interface permits, a
     * permitted sealed sub-interface being walked in turn (WEB-HANDLER-OUTCOME-1). A type met twice is read once.
     *
     * @param permittedBy the sealed interface that permits {@code qName}, {@code null} for {@code R} itself; only
     *                    names the origin in the error
     * @throws RouteTableException if a type is unknown to the build, or is neither a record nor a sealed interface
     *                             (WEB-HANDLER-OUTCOME-2)
     */
    private static void collect(
            @NotNull String site,
            @NotNull String qName,
            @Nullable String permittedBy,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, KekropRecord> into,
            @NotNull Set<String> visited) {
        if (!visited.add(qName)) {
            return;
        }
        KekropClass<?> clazz = resolver.apply(qName);
        String origin =
                permittedBy == null
                        ? "the refusal type R '" + qName + "' of Outcome<T, R>"
                        : "the type '" + qName + "' permitted by the sealed '" + permittedBy + "'";
        if (clazz == null) {
            throw new RouteTableException(
                    site
                            + ": "
                            + origin
                            + " is not known to this build, so its refusal"
                            + " records cannot be read (WEB-HANDLER-OUTCOME-2)");
        }
        switch (clazz) {
            case KekropRecord record -> into.put(qName, record);
            case KekropInterface sealed
                    when sealed.getModifierList().contains(KekropModifier.SEALED) -> {
                for (KekropComplexType permitted : sealed.getPermittedSubclassList()) {
                    collect(site, permitted.getName(), qName, resolver, into, visited);
                }
            }
            default ->
                    throw new RouteTableException(
                            site
                                    + ": "
                                    + origin
                                    + " is neither a record nor a sealed"
                                    + " interface; the refusal type of an Outcome must be a record implementing KekropRefusal or a"
                                    + " sealed interface extending it whose permitted subtypes are records or sealed interfaces"
                                    + " (WEB-HANDLER-OUTCOME-2)");
        }
    }

    /**
     * Resolves the status and the code of one refusal record and checks its components.
     *
     * @throws RouteTableException if the status is missing or outside {@code 400..499} (WEB-HANDLER-OUTCOME-6), the
     *                             code is missing or malformed (WEB-HANDLER-OUTCOME-7), a component is named like
     *                             a member of the problem body (WEB-HANDLER-OUTCOME-8), or the record writes itself
     *                             (WEB-HANDLER-OUTCOME-18)
     */
    private static Refusal resolveOne(
            @NotNull String site,
            @NotNull KekropRecord record,
            @NotNull Function<String, KekropClass<?>> resolver) {
        String qName = record.getQName();
        Integer status = RouteTableBuilder.resolveStatusCode(qName, resolver, new HashSet<>());
        if (status == null) {
            throw new RouteTableException(
                    site
                            + ": the refusal type '"
                            + qName
                            + "' has no @StatusCode; every"
                            + " refusal record must carry one within 400..499 (WEB-HANDLER-OUTCOME-6)");
        }
        if (status < 400 || status > 499) {
            throw new RouteTableException(
                    site
                            + ": the refusal type '"
                            + qName
                            + "' has the status "
                            + status
                            + " in its @StatusCode, but a refusal status must be within 400..499"
                            + " (WEB-HANDLER-OUTCOME-6)");
        }
        String code;
        try {
            code = RouteTableBuilder.resolveErrorCode(qName, resolver, new HashSet<>());
        } catch (RouteTableException malformed) {
            throw new RouteTableException(
                    site
                            + ": the refusal type '"
                            + qName
                            + "' has a malformed error code: "
                            + malformed.getMessage()
                            + " (WEB-HANDLER-OUTCOME-7)",
                    malformed);
        }
        if (code == null) {
            throw new RouteTableException(
                    site
                            + ": the refusal type '"
                            + qName
                            + "' has no explicit @ErrorCode;"
                            + " a refusal has no status-derived fallback code (WEB-HANDLER-OUTCOME-7)");
        }
        for (KekropField field : record.getFieldMap().values()) {
            if (!field.isStatic() && RESERVED_COMPONENTS.contains(field.getName())) {
                throw new RouteTableException(
                        site
                                + ": the refusal type '"
                                + qName
                                + "' has a component named '"
                                + field.getName()
                                + "', which is a member of the problem body (status, title, detail, code"
                                + " and errors are reserved) (WEB-HANDLER-OUTCOME-8)");
            }
        }
        // The problem body unwraps the record's components; custom output is nested instead and no
        // longer matches the document.
        String selfWriting = BodyTypeRefusals.selfWritingAnnotation(record, resolver);
        if (selfWriting != null) {
            throw new RouteTableException(
                    site
                            + ": the refusal type '"
                            + qName
                            + "' writes itself by "
                            + selfWriting
                            + ", its own or inherited, but a refusal body is one member per record"
                            + " component (WEB-HANDLER-OUTCOME-18)");
        }
        return new Refusal(record, status, code);
    }

    /**
     * The distinct statuses of {@code refusals}, in first-seen order: what joins the failure-code set of the route
     * (WEB-HANDLER-FAILURECODES-11).
     */
    @NotNull
    static Set<Integer> statusesOf(@NotNull List<Refusal> refusals) {
        Set<Integer> statuses = new LinkedHashSet<>();
        for (Refusal refusal : refusals) {
            statuses.add(refusal.status());
        }
        return statuses;
    }
}

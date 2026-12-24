package org.kekrop.web.handler.route;

import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One route in the build-time route table: a path+verb pair, the controller method that
 * serves it, every parameter's own binding, the return type, the success status and every failure
 * status the route can reach. Immutable — built once by {@link RouteTableBuilder} and never mutated.
 *
 * <p>This is a BUILD-TIME model, deliberately not the same object as {@code kekrop-web-core}'s own
 * runtime {@code RouteTable} (a different module this one must never depend on) — see this
 * module's own WEB-HANDLER-CLASSES-5 for the boundary. It is designed as plain
 * data for the later Tasks that read it (the group-interface implementations, the generated
 * dispatcher, the generated API document).
 *
 * @param verb              the HTTP verb this route answers, never {@code null}
 * @param path              the joined, slash-normalized route path AS DECLARED — template segments
 *                          keep their own names (e.g. {@code "/users/{id}"}), never {@code null}
 * @param declaringClass    the controller's own qualified class name, never {@code null}
 * @param declaringMethod   the route handler method's own name (not a full descriptor — this
 *                          framework never overloads a route method by parameter shape, since the
 *                          parameter list is bound entirely by annotation, not by Java overload
 *                          resolution), never {@code null}
 * @param parameters        every bound parameter/group-member, in declaration order, never {@code
 *                          null}
 * @param returnTypeName    the fully qualified Java type name of the method's own return type (the
 *                          body type argument {@code T} when the return type is {@code Response<T>} or
 *                          {@code Outcome<T, R>}), or
 *                          {@code "void"}, never {@code null}
 * @param successCode       the success-path HTTP status ({@code @Status}, else 200; always 204 for
 *                          {@code void} and {@code Outcome<Void, R>})
 * @param failureCodes      every failure-path HTTP status this route can reach, sorted ascending,
 *                          never {@code null} or empty (500 is always a member); it includes the
 *                          statuses of the declared {@code throws} types of the route method and of its
 *                          applied interceptors' {@code before(...)} (WEB-HANDLER-FAILURECODES-1 to -9
 *                          specify the derivation)
 * @param maxBodySizeBytes  the per-route request-body size cap this route's own {@code @MaxBodySize}
 *                          resolves to, or {@code null} when the route
 *                          declares none and keeps using the server's own configured global default
 *                          ({@code web.max-body-size-bytes}) — see {@link RouteTableBuilder
 *                          #resolveMaxBodySizeBytes} for how this value is derived and validated
 */
public record RouteEntry(
        @NotNull HttpVerb verb,
        @NotNull String path,
        @NotNull String declaringClass,
        @NotNull String declaringMethod,
        @NotNull List<RouteParameter> parameters,
        @NotNull String returnTypeName,
        int successCode,
        @NotNull SortedSet<Integer> failureCodes,
        @Nullable Long maxBodySizeBytes) {

    /**
     * Canonical constructor: stores {@code parameters} and {@code failureCodes} as unmodifiable copies, so
     * later changes to the passed collections never reach this entry.
     *
     * @throws NullPointerException if any component other than {@code maxBodySizeBytes} is {@code null}
     */
    public RouteEntry {
        Objects.requireNonNull(verb, "verb must not be null");
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(declaringClass, "declaringClass must not be null");
        Objects.requireNonNull(declaringMethod, "declaringMethod must not be null");
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters must not be null"));
        Objects.requireNonNull(returnTypeName, "returnTypeName must not be null");
        failureCodes =
                java.util.Collections.unmodifiableSortedSet(
                        new java.util.TreeSet<>(
                                Objects.requireNonNull(
                                        failureCodes, "failureCodes must not be null")));
    }

    /**
     * The duplicate-detection key ("a duplicate path+verb ... is a build-time
     * error"): the verb, plus the path with every {@code {template}} segment normalized to a single
     * canonical placeholder. Two routes whose template segments differ only by NAME (e.g.
     * {@code /users/{id}} and {@code /users/{code}}) match the identical request at runtime — a
     * template is a positional wildcard, never compared by name — so they collide under this key even
     * though their {@link #path()} strings differ.
     *
     * @return the verb+normalized-path duplicate key, never {@code null}
     */
    @NotNull
    public String duplicateKey() {
        return verb + " " + canonicalize(path);
    }

    @NotNull
    private static String canonicalize(@NotNull String path) {
        StringBuilder result = new StringBuilder();
        for (String segment : path.split("/")) {
            if (segment.isEmpty()) {
                // A leading "/" (or a normalized path's own separator) yields an empty leading
                // token from String.split; skip it rather than emit a doubled "//".
                continue;
            }
            boolean template = segment.startsWith("{") && segment.endsWith("}");
            result.append('/').append(template ? "{}" : segment);
        }
        return result.isEmpty() ? "/" : result.toString();
    }
}

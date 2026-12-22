package org.kekrop.web.handler.route;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One route handler method parameter's own binding, as recorded in the route table —
 * its source, key, Java type and optionality. Immutable; built once while reading the controller and
 * never mutated afterward.
 *
 * <p>For a {@link ParameterSource#PATH}/{@link ParameterSource#QUERY}/{@link ParameterSource#HEADER}/
 * {@link ParameterSource#COOKIE} parameter this describes ONE bound member of the group interface, not
 * the group parameter itself — the route table records the group's own members flattened, since that
 * is what {@code kekrop-web-handler}'s later Tasks (the generated implementation, the
 * generated dispatcher) actually need to bind against. {@link #declaringGroupInterface()} names which
 * interface the member came from, so a diagnostic can point at both the route and the group.
 *
 * @param source                the parameter's declared source, never {@code null}
 * @param key                   the binding key: the path template name, query/header/cookie key, or
 *                              (for {@link ParameterSource#BODY}/{@link ParameterSource#CLIENT_IP}) the
 *                              method parameter's own name, never {@code null}
 * @param javaTypeName          the fully qualified Java type name (or a primitive's own name, e.g.
 *                              {@code "int"}), never {@code null}
 * @param nullable              whether this parameter/member is optional ({@code @Nullable}, or a
 *                              {@code @Query} default) rather than mandatory
 * @param repeated              whether this member is declared {@code List<T>}: the repeated occurrences of a
 *                              query key, or the comma-separated items of a header ({@code @QueryGroup} and
 *                              {@code @HeaderGroup} members only — always {@code false} elsewhere)
 * @param defaultValue          the {@code @Query(def = ...)} default, already parsed against
 *                              {@code javaTypeName} and recorded as its build-time-constant text form,
 *                              or {@code null} when this member declares no default
 * @param declaringGroupInterface the qualified name of the group interface this member is declared
 *                              on, or {@code null} for a {@link ParameterSource#BODY}/{@link
 *                              ParameterSource#CLIENT_IP} parameter (bound directly on the route
 *                              handler method, no group interface involved)
 * @param docText               the {@code @Doc} text carried by the group member this parameter
 * binds, read directly off the member at binding time — never
 *                              reconstructed afterward — or {@code null} when the member carries no
 *                              {@code @Doc} at all, or for a {@link ParameterSource#BODY}/{@link
 *                              ParameterSource#CLIENT_IP} parameter (no group member involved)
 * @param interceptorQName      for a {@link ParameterSource#INTERCEPTOR} parameter, the qualified name
 *                              of the {@code Interceptor} implementation serving the marker annotation
 *                              named by {@link #key()}; {@code null} for every other source
 */
public record RouteParameter(
        @NotNull ParameterSource source,
        @NotNull String key,
        @NotNull String javaTypeName,
        boolean nullable,
        boolean repeated,
        @Nullable String defaultValue,
        @Nullable String declaringGroupInterface,
        @Nullable String docText,
        @Nullable String interceptorQName) {

    public RouteParameter {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(javaTypeName, "javaTypeName must not be null");
    }
}

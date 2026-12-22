package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a per-route override of the non-multipart request-body size cap ("Decisions (user,
 * 2026-09-24)": "Per-route override {@code @MaxBodySize(bytes)} lands now").
 *
 * <p><b>What it overrides.</b> Every non-multipart request body is capped by {@code
 * KekropWebConfig#maxBodySizeBytes()} ({@code web.max-body-size-bytes} in {@code kekrop.properties},
 * default 1 MiB — {@code WEB-CORE-BODY-1}). A route handler method carrying this
 * annotation uses {@link #value()} instead, for that route only — larger or smaller than the server's
 * own global default; a route with no {@code @MaxBodySize} is unaffected and keeps using the global
 * value. The resolved effective limit is enforced entirely in {@code kekrop-web-core}'s dispatch path
 * ({@code RequestDispatchHandler}), never by generated code: a declared {@code Content-Length} above the
 * effective limit is refused before the body is read, and a body without a declared length is cut the
 * instant the running total crosses it — both cases answer {@code 413}, {@code code}
 * {@code CONTENT_TOO_LARGE}.
 *
 * <p><b>Declaration only — the logic lives elsewhere.</b> This module declares the annotation and its
 * contract; resolving it at build time and handing the resulting value to the core route registration
 * (a per-route argument on {@code RouteTable.Builder#route(...)}, {@code WEB-CORE-BODY-4}) is
 * {@code kekrop-web-handler}'s own concern, not enforced here.
 *
 * <p><b>Must be strictly positive.</b> {@link #value()} is a byte count; a non-positive value has no
 * honest reading as a body-size limit. Enforced at build time by {@code kekrop-web-handler} — this
 * annotation itself performs no validation, the same division of labor {@link Query#def()} and
 * {@link Example#value()} already use for a build-checked annotation member.
 *
 * <p><b>Does not apply to a multipart route</b>; it fails the build there ({@code WEB-BODY-12}).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface MaxBodySize {

    /**
     * The per-route request-body size cap, in bytes, overriding {@code
     * KekropWebConfig#maxBodySizeBytes()} for this route only. Must be strictly positive — enforced at
     * build time by {@code kekrop-web-handler}, not by this annotation.
     *
     * @return the per-route body-size cap in bytes
     */
    long value();
}

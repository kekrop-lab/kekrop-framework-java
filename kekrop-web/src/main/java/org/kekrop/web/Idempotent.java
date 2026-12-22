package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Makes a {@link Post @Post}, {@link Put @Put} or {@link Patch @Patch} route replay-safe through the
 * {@code Idempotency-Key} request header ({@code WEB-IDEMPOTENT-1}): a repeat of the same request with the
 * same key is answered with the stored response and the route is not run again. Unless
 * {@link #requestFingerprint()} is switched off, "the same request" includes the request target and body:
 * the same key with another request is refused instead of replayed.
 *
 * <p>Every verb of the annotated method must be one of the three: a method that also carries another verb
 * annotation (each verb occurrence is a route) fails the build, as does one with no verb at all.
 *
 * <p>The annotation's shape is {@code WEB-IDEMPOTENT-1}. Only the build-time handler reads it: where it may
 * stand and which misuse fails the build is the generator's behaviour ({@code WEB-HANDLER-IDEMPOTENT-1} and
 * the facts after it). The application also needs {@code kekrop-web-idempotency} on its classpath
 * ({@code WEB-HANDLER-IDEMPOTENT-3}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface Idempotent {

    /**
     * Whether the {@code Idempotency-Key} header is mandatory: a missing header is answered with 400 when
     * {@code true}, and the route runs as without {@code @Idempotent} when {@code false}.
     *
     * @return {@code true} when the header is mandatory
     */
    boolean required() default true;

    /**
     * How long a stored response is kept, an ISO-8601 duration such as {@code PT24H} or {@code P365D};
     * checked at build time.
     *
     * @return the retention as an ISO-8601 duration string
     */
    String keep() default "PT24H";

    /**
     * Whether the request is fingerprinted: the store keeps a SHA-256 of the request target and body and
     * answers 422 {@code IDEMPOTENCY_KEY_REUSED} when the same key comes with another request. Set it to
     * {@code false} on a route whose body carries a secret such as a password: nothing derived from the body
     * is then stored, a repeat of the key replays whatever the body is, no raw body is read for it and the
     * operation has no 422; a multipart {@code @Body} is then allowed.
     *
     * <p>Why a switch: even a digest of a short or guessable secret can be tested by guessing, so the only
     * safe store of such a body is none ({@code WEB-IDEMPOTENT-4}). The price is that a key reused with
     * another body is replayed, not refused. Switching a route from one setting to the other keeps the keys
     * already stored valid ({@code WEB-IDEMPOTENCY-FINGERPRINT-10}, {@code WEB-IDEMPOTENCY-FINGERPRINT-11}).
     *
     * @return {@code true} when the request is fingerprinted (the default)
     */
    boolean requestFingerprint() default true;
}

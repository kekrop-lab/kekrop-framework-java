package org.kekrop.web;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An outbound cookie, attached to a {@link Response} via {@link Response#cookie(ResponseCookie)}
 * ({@code WEB-RESPONSE-7}).
 *
 * <p><b>Not named {@code Cookie}.</b> That simple name is already the inbound, per-member binding
 * annotation ({@link Cookie @Cookie}, placed on a {@link CookieGroup @CookieGroup} interface method) —
 * the two concepts are unrelated (inbound cookies are read-only strings; this type is what the server
 * writes back) and cannot share a name in this package. {@code ResponseCookie} names what it actually
 * is: the cookie half of an outbound {@link Response}.
 *
 * <p><b>Secure by default.</b> {@link #builder(String, String)} starts every cookie with {@code
 * HttpOnly}, {@code Secure} and {@code SameSite=Lax} already set — a consumer must explicitly relax
 * one to get anything weaker, never the other way around. Relaxing {@code Secure} for local
 * (plain-HTTP) development is a runtime configuration concern ({@code kekrop-web-core}'s own config
 * flag), not a builder default this module can safely lower on its own.
 *
 * <p><b>Optional attributes.</b> {@code Path} ({@link Builder#path(String)}) and {@code Max-Age}
 * ({@link Builder#maxAge(Duration)}) are absent unless set: an absent path leaves the browser's default
 * path rule in force and an absent lifetime makes a session cookie. Neither is validated against the
 * wire format by the builder beyond the checks its own {@code @throws} lists; an invalid path is refused
 * by the server when the response is written ({@code WEB-RESPONSE-13}).
 *
 * <p><b>Immutable and final.</b> Built once via {@link Builder}, then read-only; there is no in-place
 * mutator and no subclass.
 */
public final class ResponseCookie {

    private final @NotNull String name;
    private final @NotNull String value;
    private final boolean httpOnly;
    private final boolean secure;
    private final @NotNull SameSite sameSite;
    private final @Nullable String path;
    private final @Nullable Duration maxAge;

    private ResponseCookie(@NotNull Builder builder) {
        this.name = builder.name;
        this.value = builder.value;
        this.httpOnly = builder.httpOnly;
        this.secure = builder.secure;
        this.sameSite = builder.sameSite;
        this.path = builder.path;
        this.maxAge = builder.maxAge;
    }

    /**
     * Starts building an outbound cookie with the given name and value, defaulting to
     * {@code HttpOnly}, {@code Secure} and {@link SameSite#LAX}.
     *
     * @param name  the cookie's name, never {@code null}
     * @param value the cookie's value, never {@code null}
     * @return a new builder seeded with the secure defaults
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     */
    public static @NotNull Builder builder(@NotNull String name, @NotNull String value) {
        return new Builder(name, value);
    }

    /**
     * This cookie's name.
     *
     * @return the cookie name
     */
    public @NotNull String name() {
        return name;
    }

    /**
     * This cookie's value.
     *
     * @return the cookie value
     */
    public @NotNull String value() {
        return value;
    }

    /**
     * Whether this cookie is marked {@code HttpOnly} (withheld from client-side script access).
     * Defaults to {@code true}.
     *
     * @return {@code true} if {@code HttpOnly} is set
     */
    public boolean httpOnly() {
        return httpOnly;
    }

    /**
     * Whether this cookie is marked {@code Secure} (sent only over HTTPS). Defaults to {@code true}.
     *
     * @return {@code true} if {@code Secure} is set
     */
    public boolean secure() {
        return secure;
    }

    /**
     * This cookie's {@code SameSite} attribute. Defaults to {@link SameSite#LAX}.
     *
     * @return the {@code SameSite} attribute
     */
    public @NotNull SameSite sameSite() {
        return sameSite;
    }

    /**
     * This cookie's {@code Path} attribute, stored exactly as given to the builder
     * ({@code WEB-RESPONSE-14}).
     *
     * @return the path, or {@code null} when none was set
     */
    public @Nullable String path() {
        return path;
    }

    /**
     * This cookie's lifetime ({@code Max-Age}); {@link Duration#ZERO} deletes the cookie. Always a
     * whole number of seconds, never negative ({@code WEB-RESPONSE-15}).
     *
     * @return the lifetime, or {@code null} for a session cookie
     */
    public @Nullable Duration maxAge() {
        return maxAge;
    }

    /**
     * Builds an immutable {@link ResponseCookie}, starting from the secure-by-default attribute set
     * ({@code HttpOnly}, {@code Secure}, {@link SameSite#LAX}) and relaxing only what is explicitly
     * asked for.
     */
    public static final class Builder {

        private final @NotNull String name;
        private final @NotNull String value;
        private boolean httpOnly = true;
        private boolean secure = true;
        private @NotNull SameSite sameSite = SameSite.LAX;
        private @Nullable String path;
        private @Nullable Duration maxAge;

        private Builder(@NotNull String name, @NotNull String value) {
            this.name = Objects.requireNonNull(name, "name must not be null");
            this.value = Objects.requireNonNull(value, "value must not be null");
        }

        /**
         * Sets whether this cookie is marked {@code HttpOnly}. Defaults to {@code true}.
         *
         * @param httpOnly the new {@code HttpOnly} setting
         * @return this builder
         */
        public @NotNull Builder httpOnly(boolean httpOnly) {
            this.httpOnly = httpOnly;
            return this;
        }

        /**
         * Sets whether this cookie is marked {@code Secure}. Defaults to {@code true}; relax only for
         * a deliberate, recorded reason (e.g. local plain-HTTP development).
         *
         * @param secure the new {@code Secure} setting
         * @return this builder
         */
        public @NotNull Builder secure(boolean secure) {
            this.secure = secure;
            return this;
        }

        /**
         * Sets this cookie's {@code SameSite} attribute. Defaults to {@link SameSite#LAX}.
         *
         * @param sameSite the new {@code SameSite} attribute, never {@code null}
         * @return this builder
         * @throws NullPointerException if {@code sameSite} is {@code null}
         */
        public @NotNull Builder sameSite(@NotNull SameSite sameSite) {
            this.sameSite = Objects.requireNonNull(sameSite, "sameSite must not be null");
            return this;
        }

        /**
         * Sets this cookie's {@code Path} attribute. Absent by default. The path is stored verbatim and
         * its characters are not validated here; the server checks them when the response is written
         * ({@code WEB-RESPONSE-13}, {@code WEB-RESPONSE-14}).
         *
         * @param path the cookie path, never {@code null}
         * @return this builder
         * @throws NullPointerException if {@code path} is {@code null}
         */
        public @NotNull Builder path(@NotNull String path) {
            this.path = Objects.requireNonNull(path, "path must not be null");
            return this;
        }

        /**
         * Sets this cookie's lifetime ({@code Max-Age}). Absent by default (a session cookie).
         * {@link Duration#ZERO} is legal and deletes the cookie ({@code WEB-RESPONSE-15}).
         *
         * @param maxAge the lifetime, never {@code null}, never negative, whole seconds only
         * @return this builder
         * @throws NullPointerException     if {@code maxAge} is {@code null}
         * @throws IllegalArgumentException if {@code maxAge} is negative or has a fractional-second
         *                                  part (the wire value {@code Max-Age=<seconds>} must equal the
         *                                  stored duration, never a silent truncation)
         */
        public @NotNull Builder maxAge(@NotNull Duration maxAge) {
            Objects.requireNonNull(maxAge, "maxAge must not be null");
            if (maxAge.isNegative()) {
                throw new IllegalArgumentException(
                        "maxAge must not be negative (WEB-RESPONSE-15): " + maxAge);
            }
            if (maxAge.getNano() != 0) {
                throw new IllegalArgumentException(
                        "maxAge must be a whole number of seconds (WEB-RESPONSE-15): " + maxAge);
            }
            this.maxAge = maxAge;
            return this;
        }

        /**
         * Builds the immutable {@link ResponseCookie}.
         *
         * @return the built cookie
         */
        public @NotNull ResponseCookie build() {
            return new ResponseCookie(this);
        }
    }
}

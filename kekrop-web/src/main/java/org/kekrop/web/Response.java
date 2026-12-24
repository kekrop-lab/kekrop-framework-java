package org.kekrop.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A route handler method's return value when it needs to set response headers and/or outbound
 * cookies alongside its body ({@code WEB-RESPONSE-4}).
 * Returning a plain DTO directly stays fully supported — {@code Response} is only needed once headers
 * or cookies are involved.
 *
 * <p><b>No status member, so the status stays single-sourced</b> ({@code WEB-RESPONSE-9}). The success
 * status comes from {@link Status @Status} on the method (or the implicit {@code 200}/{@code 204}) and the
 * failure status from {@link StatusCode @StatusCode} on the thrown exception's class, both resolved at
 * build time; a status here as well could disagree with them at run time. The one alternative outcome is
 * typed, not a free status: the not-modified outcome of a {@link ConditionalGet @ConditionalGet} route
 * ({@code WEB-RESPONSE-17}), built by {@link #notModified(String)} and reported to the generated
 * dispatcher by {@link #notModified()}. A route therefore still cannot choose an arbitrary status.
 *
 * <p><b>A concrete type argument is mandatory.</b> {@code Response<?>}/{@code Response<Object>} is a
 * build-time error, enforced by {@code kekrop-web-handler} — not by this class, which places no bound
 * on {@code T} itself, since a generated dispatcher needs a concrete body type to serialize against.
 *
 * <p><b>Final and immutable — deliberately non-extensible.</b> {@link #header(String, String)} and
 * {@link #cookie(ResponseCookie)} each return a new instance rather than mutating this one, so a
 * {@code Response} handed out to one caller can never be silently changed by another holder of the
 * same reference.
 *
 * @param <T> the response body's own type; a controller method with no set body still names one via
 *            its own return type, e.g. {@code Response<Void>}, or {@code Outcome<Void, R>} for a route that
 *            can also refuse, together with {@link #of(Object) of(null)}
 */
public final class Response<T> {

    private final @Nullable T body;
    private final @NotNull Map<String, List<String>> headers;
    private final @NotNull List<ResponseCookie> cookies;
    private final boolean notModified;

    private Response(
            @Nullable T body,
            @NotNull Map<String, List<String>> headers,
            @NotNull List<ResponseCookie> cookies,
            boolean notModified) {
        this.body = body;
        this.headers = headers;
        this.cookies = cookies;
        this.notModified = notModified;
    }

    /**
     * Creates the not-modified outcome of a {@link ConditionalGet @ConditionalGet} route
     * ({@code WEB-RESPONSE-17}): no body and the {@code ETag} header set to {@code entityTag}.
     * {@link #header(String, String)} and {@link #cookie(ResponseCookie)} remain usable on it, for
     * example for {@code Cache-Control} and {@code Vary}.
     *
     * <p>Only a {@code @ConditionalGet} route may return it: the generated dispatcher answers {@code 304}
     * for such a route and {@code 500} for any other. Because {@code header(...)} appends, calling
     * {@code header("ETag", ...)} on the result adds a second {@code ETag} value instead of replacing this
     * one; the tag is given here, once.
     *
     * @param entityTag the full wire form of an RFC 9110 section 8.8.3 entity-tag, strong
     *                  ({@code "a3f9"}) or weak ({@code W/"a3f9"})
     * @param <T>       the response body's own type
     * @return the new not-modified response, whose {@link #body()} is {@code null}
     * @throws NullPointerException     if {@code entityTag} is {@code null}
     * @throws IllegalArgumentException if {@code entityTag} is not such an entity-tag; the message names
     *                                  the value
     */
    public static <T> @NotNull Response<T> notModified(@NotNull String entityTag) {
        EntityTags.requireEntityTag(entityTag);
        return new Response<>(null, Map.of("ETag", List.of(entityTag)), List.of(), true);
    }

    /**
     * Whether this response is the not-modified outcome built by {@link #notModified(String)}. The
     * generated dispatcher reads it to answer {@code 304}; a route has no reason to call it. It stays
     * {@code true} on a copy made by {@link #header(String, String)} or {@link #cookie(ResponseCookie)}.
     *
     * @return {@code true} for the not-modified outcome, {@code false} for a response made by
     *         {@link #of(Object)}
     */
    public boolean notModified() {
        return notModified;
    }

    /**
     * Creates a response carrying the given body and no headers or cookies yet.
     *
     * @param body the response body; {@code null} for a method whose return type is itself
     *             {@code @Nullable} (mapped to {@code 404} on an actual {@code null} — see
     *             {@link Status @Status}), or for the success of a route returning {@code Outcome<Void, R>},
     *             which needs no {@code @Nullable} and answers {@code 204}
     *             ({@code WEB-HANDLER-OUTCOME-20})
     * @param <T>  the response body's own type
     * @return the new response
     */
    public static <T> @NotNull Response<T> of(@Nullable T body) {
        return new Response<>(body, Map.of(), List.of(), false);
    }

    /**
     * Returns a new response, otherwise identical to this one, with the given header value appended.
     * Appending a second value under an already-used name adds to that header's own value list
     * (HTTP headers may legitimately repeat) rather than replacing the first.
     *
     * @param name  the header name, never {@code null}
     * @param value the header value, never {@code null}
     * @return the new response carrying this header value in addition to any already present
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     */
    public @NotNull Response<T> header(@NotNull String name, @NotNull String value) {
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(value, "value must not be null");
        Map<String, List<String>> nextHeaders = new LinkedHashMap<>(headers);
        List<String> values = new ArrayList<>(nextHeaders.getOrDefault(name, List.of()));
        values.add(value);
        nextHeaders.put(name, List.copyOf(values));
        return new Response<>(body, Map.copyOf(nextHeaders), cookies, notModified);
    }

    /**
     * Returns a new response, otherwise identical to this one, with the given outbound cookie
     * attached in addition to any already present.
     *
     * @param cookie the outbound cookie to attach, never {@code null}
     * @return the new response carrying this cookie in addition to any already present
     * @throws NullPointerException if {@code cookie} is {@code null}
     */
    public @NotNull Response<T> cookie(@NotNull ResponseCookie cookie) {
        Objects.requireNonNull(cookie, "cookie must not be null");
        List<ResponseCookie> nextCookies = new ArrayList<>(cookies);
        nextCookies.add(cookie);
        return new Response<>(body, headers, List.copyOf(nextCookies), notModified);
    }

    /**
     * This response's body.
     *
     * @return the response body, or {@code null} if none
     */
    public @Nullable T body() {
        return body;
    }

    /**
     * This response's headers, each name mapped to its own (possibly multi-valued) list, in the order
     * they were added. Never {@code null}; empty if none were set.
     *
     * @return an immutable map of immutable value lists; no accessor of this class allows mutation
     */
    public @NotNull Map<String, List<String>> headers() {
        return headers;
    }

    /**
     * This response's outbound cookies, in the order they were added. Never {@code null}; empty if
     * none were set.
     *
     * @return an immutable list
     */
    public @NotNull List<ResponseCookie> cookies() {
        return cookies;
    }
}

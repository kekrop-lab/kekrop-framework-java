package org.kekrop.web.handler.route;

/**
 * Where one route handler method parameter's value comes from ("every parameter declares its
 * source; nothing is implicit").
 *
 * <p>{@link #PATH}/{@link #QUERY}/{@link #HEADER}/{@link #COOKIE} are group-interface sources — the
 * parameter's declared type is an interface carrying {@code @PathGroup}/{@code @QueryGroup}/
 * {@code @HeaderGroup}/{@code @CookieGroup}, never a bare scalar. {@link #BODY} and {@link #CLIENT_IP}
 * are the two parameter-level markers ({@code @Body}, {@code @ClientIp}).
 */
public enum ParameterSource {

    /** A {@code @PathGroup}-marked interface parameter, bound to path-template segments. */
    PATH,

    /** A {@code @QueryGroup}-marked interface parameter, bound to query-string keys. */
    QUERY,

    /** A {@code @HeaderGroup}-marked interface parameter, bound to inbound request headers. */
    HEADER,

    /** A {@code @CookieGroup}-marked interface parameter, bound to inbound cookies. */
    COOKIE,

    /** The {@code @Body}-marked parameter carrying the request body (JSON or multipart). */
    BODY,

    /** The {@code @ClientIp}-marked parameter carrying the request's socket-level client address. */
    CLIENT_IP,

    /**
     * A parameter carrying a consumer-declared marker annotation whose own declaration names a serving
     * {@code Interceptor} via {@code @Intercepts} — the interceptor ran and this parameter
     * receives its produced value.
     */
    INTERCEPTOR
}

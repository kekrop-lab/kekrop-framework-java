package org.kekrop.web.core.server;

import org.jetbrains.annotations.NotNull;

/**
 * The one-route invocation contract a generated controller dispatcher implements (codegen emits a
 * separate dispatcher class per controller). {@link RequestDispatchHandler}
 * (this module's own Jetty adapter) is the one caller: it selects a {@link
 * org.kekrop.web.core.route.RouteMatch.Handled} via {@link org.kekrop.web.core.route.RouteTable} and
 * invokes {@link #handle(KekropWebRequest, KekropWebResponse)} exactly once per matched request.
 *
 * <p><b>No Jetty type anywhere in this contract</b> — {@link KekropWebRequest} and {@link
 * KekropWebResponse} are this module's own facades, so a class generated against this interface never
 * needs to import, or even know about, the underlying HTTP server
 * ({@code WEB-CORE-REGISTRAR-4}).
 *
 * <p><b>Failure handling is layered, not this interface's own job.</b> A generated dispatcher recognizes
 * whichever thrown exception types it was built against (via {@code @StatusCode}, resolved once at
 * build time — {@link org.kekrop.web.KekropWebException}'s own Javadoc: the runtime never reads that
 * annotation) and is expected to write its own mapped error response before returning. Any exception
 * that still escapes {@link #handle(KekropWebRequest, KekropWebResponse)} is therefore, by construction,
 * one no generated code recognized — {@link RequestDispatchHandler} maps it to a plain {@code 500},
 * logged in full, leaking nothing into the response.
 *
 * <p>Declared {@code throws Exception} so a generated dispatcher never has to wrap a checked exception a
 * controller method's own signature happens to declare.
 */
@FunctionalInterface
public interface KekropWebHandler {

    /**
     * Serves one matched request: reads whatever {@code request} carries, invokes the underlying
     * controller method, and writes exactly one response via {@code response} (a {@code writeJson}/
     * {@code writeProblem}/{@code writeEmpty} call — see {@link KekropWebResponse}).
     *
     * @param request  the matched request, carrying its bound path variables, never {@code null}
     * @param response the response writer for this one request, never {@code null}
     * @throws Exception on any failure this handler does not itself recover from; see the class Javadoc
     *                    for what happens to it
     */
    void handle(@NotNull KekropWebRequest request, @NotNull KekropWebResponse response)
            throws Exception;
}

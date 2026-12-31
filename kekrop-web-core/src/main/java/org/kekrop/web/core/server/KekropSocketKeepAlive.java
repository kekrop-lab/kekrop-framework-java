package org.kekrop.web.core.server;

/**
 * The keep-alive a socket asks for through {@link KekropSocketHandler#keepAlive()}: the server sends
 * a ping frame on every open connection and closes one whose ping stays unanswered ({@code
 * WEB-CORE-KEEPALIVE-1}).
 *
 * @param intervalSeconds    seconds between the opening of a connection and its first ping, and
 *                           between pings; a ping that is still unanswered delays the next one; at
 *                           least 1
 * @param pongTimeoutSeconds seconds a ping may stay unanswered, not counting time inside a callback
 *                           of the connection (after such a callback the close may come up to one
 *                           second later, {@code WEB-CORE-KEEPALIVE-7}); at least 1
 * @param closeCode          the status of the close: {@code 1000} or a code from {@code 3000} to
 *                           {@code 4999}
 */
public record KekropSocketKeepAlive(int intervalSeconds, int pongTimeoutSeconds, int closeCode) {

    /**
     * Refuses bad values where the keep-alive is built.
     *
     * @throws IllegalArgumentException if a time is below 1 second or the close code is not one
     *                                  {@link KekropSocketConnection#close(int, String)} accepts
     */
    public KekropSocketKeepAlive {
        if (intervalSeconds < 1) {
            throw new IllegalArgumentException(
                    "A keep-alive interval must be at least 1 second, got "
                            + intervalSeconds
                            + ".");
        }
        if (pongTimeoutSeconds < 1) {
            throw new IllegalArgumentException(
                    "A keep-alive time without an answer must be at least 1 second, got "
                            + pongTimeoutSeconds
                            + ".");
        }
        KekropSocketConnection.requireServerCloseCode(closeCode);
    }
}

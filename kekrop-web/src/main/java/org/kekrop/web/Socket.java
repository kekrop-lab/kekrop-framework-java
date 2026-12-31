package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/**
 * Declares the annotated class as a WebSocket endpoint, at the given address ({@code WEB-SOCKET-1}).
 *
 * <p>{@link #value()} uses the same path-template syntax as a route's own path: a template segment
 * (e.g. {@code "{campaignId}"}) occupies a whole path segment. Connecting
 * is an ordinary HTTP request carrying an upgrade header, so at connect time the same path/query/
 * header/cookie parameter groups a route handler method uses ({@link PathGroup @PathGroup}/{@link
 * QueryGroup @QueryGroup}/{@link HeaderGroup @HeaderGroup}/{@link CookieGroup @CookieGroup}) work
 * unchanged.
 *
 * <p><b>The single class-level trigger for the socket half.</b> Unlike {@link Route @Route}, which is
 * optional on the HTTP side (the seven verb annotations are what actually trigger a controller class,
 * since a bare {@code @Route} declares no route to build), {@code @Socket} carries {@link
 * KekropTrigger @KekropTrigger} itself: a socket class always has an address, so there is always
 * something to mark, and no separate per-method trigger is needed the way HTTP's verb annotations are.
 * {@link OnOpen @OnOpen}/{@link OnMessage @OnMessage}/{@link OnClose @OnClose} name which event a
 * method handles once this annotation has already flagged the class for processing.
 *
 * <p><b>The socket class is never instantiated.</b> Every {@code @OnOpen}/{@code @OnMessage}/
 * {@code @OnClose} handler method declared on it is {@code static}, and the framework keeps the values
 * bound at connect time in its own registry — see {@link OnOpen @OnOpen} for the full contract. Each of
 * those methods may take its own connection as a parameter ({@code WEB-SOCKET-15}). The application's
 * own record of its connections may live anywhere, a {@code static final} thread-safe collection of the
 * marked class included; a mutable static field of that class is a build error.
 *
 * <p><b>Keep-alive, off by default</b> ({@code WEB-SOCKET-23}). With {@link #pingIntervalSeconds()}
 * above {@code 0} the server pings the client of every open connection and closes one whose ping stays
 * unanswered; {@code @OnClose} then runs once, as for any other end of a connection ({@code
 * WEB-SOCKET-24}). The other two members need that interval: written without it, their default value
 * included, they would set nothing, so the build fails.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
@KekropTrigger
public @interface Socket {

    /**
     * The address clients connect to, in the same path-template syntax as a route's own path.
     *
     * @return the socket address
     */
    String value();

    /**
     * Seconds between the opening of a connection and its first ping, and between pings ({@code
     * WEB-SOCKET-23}). A browser answers a ping by itself, with no code in the page. A negative value
     * fails the build.
     *
     * @return the interval in seconds; {@code 0} (the default) means no keep-alive
     */
    int pingIntervalSeconds() default 0;

    /**
     * Seconds a ping may stay unanswered before the server closes the connection ({@code
     * WEB-SOCKET-23}); time inside a callback of the connection does not count ({@code
     * WEB-CORE-KEEPALIVE-7}). A value below {@code 1} fails the build, and so does writing the
     * member without a {@link #pingIntervalSeconds()} above {@code 0}.
     *
     * @return the time without an answer in seconds, {@code 10} by default
     */
    int pongTimeoutSeconds() default 10;

    /**
     * The status code of the close of a connection whose ping stayed unanswered ({@code
     * WEB-SOCKET-23}): {@code 1000} or a code from {@code 3000} to {@code 4999}. Any other value
     * fails the build, and so does writing the member without a {@link #pingIntervalSeconds()}
     * above {@code 0}.
     *
     * @return the close code, {@code 4408} by default
     */
    int pongTimeoutCloseCode() default 4408;
}

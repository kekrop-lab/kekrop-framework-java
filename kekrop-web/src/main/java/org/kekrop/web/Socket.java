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
 * {@code @OnClose} handler method declared on it is {@code static}, and per-connection state lives in
 * the framework's own registry, never in the class this annotation marks — see {@link OnOpen @OnOpen}
 * for the full contract.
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
}

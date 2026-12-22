package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the annotated method as this {@link Socket @Socket} class's disconnect-time handler
 * ({@code WEB-SOCKET-12}), run once when a connection closes.
 *
 * <p>Its parameters are exactly what a route handler method's own parameters are — interceptor
 * results and the connect-time parameter groups the connection was opened with ({@link PathGroup
 * @PathGroup}/{@link QueryGroup @QueryGroup}/{@link HeaderGroup @HeaderGroup}/{@link CookieGroup
 * @CookieGroup}) — deliberately never a {@code Session} or a {@code Room} parameter: those would be
 * framework services handed to the consumer, and per-connection state lives in the framework's own
 * registry instead.
 *
 * <p><b>Must be {@code static}</b>; the {@link Socket @Socket} class is never instantiated and
 * per-connection state lives in the framework's own registry ({@code WEB-SOCKET-12}).
 *
 * <p>Its return value is sent according to whichever of {@link ToSender @ToSender}/{@link ToAddress
 * @ToAddress} the method also carries ({@code void} sends nothing regardless); at most one method may
 * combine {@code @OnClose} with a given recipient annotation — a build-time error, enforced by
 * {@code kekrop-web-handler}, not by this annotation.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface OnClose {}

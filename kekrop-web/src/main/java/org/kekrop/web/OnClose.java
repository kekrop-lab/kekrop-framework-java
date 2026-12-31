package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the annotated method as this {@link Socket @Socket} class's disconnect-time handler
 * ({@code WEB-SOCKET-12}), run once when a connection closes.
 *
 * <p>Its parameters are what a route handler method's own parameters are — interceptor results, the
 * client address ({@link ClientIp @ClientIp}) and the connect-time parameter groups the connection
 * was opened with ({@link PathGroup @PathGroup}/{@link QueryGroup @QueryGroup}/{@link
 * HeaderGroup @HeaderGroup}/{@link CookieGroup @CookieGroup}) — and, optionally, its own
 * connection: a parameter of type {@code org.kekrop.web.core.server.KekropSocketConnection}, with
 * no annotation and at any position ({@code WEB-SOCKET-15}). There is no {@code Session} or {@code
 * Room} parameter.
 *
 * <p>The connection has already ended here: a {@code close} with an accepted code and reason does
 * nothing ({@code WEB-SOCKET-20}), and a {@code send} does not throw because the connection is gone
 * ({@code WEB-SOCKET-21}). An application that keeps its connections removes this one here ({@code
 * WEB-SOCKET-22}).
 *
 * <p><b>Must be {@code static}</b>; the {@link Socket @Socket} class is never instantiated. The
 * framework keeps the values bound at connect time in its own registry ({@code WEB-SOCKET-12}).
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

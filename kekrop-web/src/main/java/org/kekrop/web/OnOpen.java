package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the annotated method as this {@link Socket @Socket} class's connect-time handler ({@code
 * WEB-SOCKET-12}), run once when a connection is accepted.
 *
 * <p>Its parameters are what a route handler method's own parameters are — interceptor results, the
 * client address ({@link ClientIp @ClientIp}) and the connect-time parameter groups ({@link
 * PathGroup @PathGroup}/{@link QueryGroup @QueryGroup}/{@link HeaderGroup @HeaderGroup}/{@link
 * CookieGroup @CookieGroup}) — and, optionally, its own connection: a parameter of type {@code
 * org.kekrop.web.core.server.KekropSocketConnection}, with no annotation and at any position
 * ({@code WEB-SOCKET-15}). There is no {@code Session} or {@code Room} parameter.
 *
 * <p><b>Must be {@code static}</b>; the {@link Socket @Socket} class is never instantiated. The
 * framework keeps the values bound at connect time in its own registry ({@code WEB-SOCKET-12}).
 *
 * <p>Its return value is sent according to whichever of {@link ToSender @ToSender}/{@link ToAddress
 * @ToAddress} the method also carries ({@code void} sends nothing regardless); at most one method may
 * combine {@code @OnOpen} with a given recipient annotation — a build-time error, enforced by
 * {@code kekrop-web-handler}, not by this annotation.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface OnOpen {}

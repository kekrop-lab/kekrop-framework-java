package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the annotated method as this {@link Socket @Socket} class's handler for one message label
 * ({@code WEB-SOCKET-7}).
 *
 * <p><b>Dispatch by the {@code type} discriminator field.</b> A socket carries plain text, so an
 * incoming message is read for its conventional {@code type} discriminator field (e.g.
 * {@code {"type":"move","x":3,"y":7}}); {@link #value()} names the label that field must carry for the
 * message to reach this method, and the remainder of the message is parsed into the method's own
 * message-DTO parameter — types known at build time, the same as HTTP's {@link Body @Body} parameter.
 * Methods of one {@link Socket @Socket} class may share a label only if their recipients differ
 * (see below).
 *
 * <p>Besides the message DTO, of which there is at most one, its parameters are what a route
 * handler method's own parameters are — interceptor results, the client address ({@link
 * ClientIp @ClientIp}) and the connect-time parameter groups the connection was opened with — and,
 * optionally, its own connection: a parameter of type {@code
 * org.kekrop.web.core.server.KekropSocketConnection}, with no annotation and at any position
 * ({@code WEB-SOCKET-15}). There is no {@code Session} or {@code Room} parameter.
 *
 * <p><b>Must be {@code static}</b>; the {@link Socket @Socket} class is never instantiated. The
 * framework keeps the values bound at connect time in its own registry ({@code WEB-SOCKET-12}).
 *
 * <p>Its return value is sent according to whichever of {@link ToSender @ToSender}/{@link ToAddress
 * @ToAddress} the method also carries ({@code void} sends nothing regardless); at most one method may
 * combine {@code @OnMessage} carrying the same {@link #value()} with a given recipient annotation — a
 * build-time error, enforced by {@code kekrop-web-handler}, not by this annotation.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface OnMessage {

    /**
     * The {@code type} discriminator label that selects this method.
     *
     * @return the message label
     */
    String value();
}

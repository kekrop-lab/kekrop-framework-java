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
 * A duplicate label on the same {@link Socket @Socket} class is a build-time error, enforced by
 * {@code kekrop-web-handler}, not by this annotation.
 *
 * <p>Besides the message DTO, its parameters are exactly what a route handler method's own parameters
 * are — interceptor results and the connect-time parameter groups the connection was opened with —
 * deliberately never a {@code Session} or a {@code Room} parameter: those would be framework services
 * handed to the consumer, and per-connection state lives in the framework's own registry instead.
 *
 * <p><b>Must be {@code static}</b>; the {@link Socket @Socket} class is never instantiated and
 * per-connection state lives in the framework's own registry ({@code WEB-SOCKET-12}).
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

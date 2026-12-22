package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Sends the annotated {@link OnOpen @OnOpen}/{@link OnMessage @OnMessage}/{@link OnClose @OnClose}
 * method's return value back to the connection that produced it ({@code WEB-SOCKET-4}).
 *
 * <p>One of the two recipient annotations a socket event handler method carries to send its return
 * value anywhere at all — the other is {@link ToAddress @ToAddress}, sent to every connection open on
 * the same {@link Socket @Socket} address. A method carrying neither recipient annotation sends
 * nothing, whatever it returns; {@code void} likewise sends nothing regardless of which recipient
 * annotation is present.
 *
 * <p><b>At most one method per (event, recipient) pair.</b> Two methods handling the same event (e.g.
 * two {@code @OnOpen} methods) both carrying {@code @ToSender} is a build-time error, enforced by
 * {@code kekrop-web-handler}, not by this annotation. Where both recipients are needed for the same
 * event, {@code @ToSender} runs first, then {@link ToAddress @ToAddress} — two separate methods, since
 * a recipient annotation composes with the event annotation rather than replacing it.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface ToSender {}

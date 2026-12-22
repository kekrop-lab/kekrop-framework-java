package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Sends the annotated {@link OnOpen @OnOpen}/{@link OnMessage @OnMessage}/{@link OnClose @OnClose}
 * method's return value to every connection currently open on the same {@link Socket @Socket} address
 * ({@code WEB-SOCKET-4}).
 *
 * <p>One of the two recipient annotations a socket event handler method carries to send its return
 * value anywhere at all — the other is {@link ToSender @ToSender}, sent only to the connection that
 * produced it. A method carrying neither recipient annotation sends nothing, whatever it returns;
 * {@code void} likewise sends nothing regardless of which recipient annotation is present.
 *
 * <p><b>There is no "room" — only the address.</b> Every connection currently open on the annotated
 * method's own {@link Socket @Socket} address receives the value; a separate "room" concept, grouping
 * connections some other way, was deliberately rejected — the address a
 * connection is open on is the only grouping this design has.
 *
 * <p><b>At most one method per (event, recipient) pair.</b> Two methods handling the same event (e.g.
 * two {@code @OnOpen} methods) both carrying {@code @ToAddress} is a build-time error, enforced by
 * {@code kekrop-web-handler}, not by this annotation. Where both recipients are needed for the same
 * event, {@link ToSender @ToSender} runs first, then {@code @ToAddress} — two separate methods, since
 * a recipient annotation composes with the event annotation rather than replacing it.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface ToAddress {}

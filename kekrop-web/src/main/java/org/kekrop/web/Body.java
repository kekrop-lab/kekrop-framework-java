package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a route handler method's parameter as bound to the request body ({@code WEB-BODY-1}).
 *
 * <p><b>Why on the parameter, not on the type.</b> Everything else a route handler method receives
 * arrives through a group interface, whose marker sits on the interface declaration itself, because a
 * group interface exists only to be a group. A request body's type is different: it is the consumer's
 * own model, leading its own life — a request body today, a field inside another DTO tomorrow — so the
 * marker belongs on the parameter using it, never on the type itself.
 *
 * <p><b>At most one per method.</b> A method may declare {@code @Body} on at most one parameter;
 * declaring it twice is a build-time error enforced by {@code kekrop-web-handler}, not by this
 * annotation.
 *
 * <p><b>JSON or multipart</b> is decided by the body type's own shape; a mismatching content type is a
 * {@code 415} ({@code WEB-BODY-3}).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.CLASS)
public @interface Body {}

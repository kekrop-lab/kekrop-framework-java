package org.kekrop.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a request-body type strict: a body member the type does not declare is refused instead of
 * ignored ({@code WEB-BODY-13}). Meaningful on a record, a plain DTO class or a {@link Variants} interface;
 * it covers every DTO and union reachable below the marked type in a body.
 *
 * <p>A pure marker with no members: the annotation performs no validation itself. What it means and where
 * it is refused belongs to {@code kekrop-web-handler}. It marks only the type it sits on: it is not
 * {@link java.lang.annotation.Inherited}, so a subtype is strict only when it is marked itself or is reached
 * below a marked type. It is silently without effect on a response and on a socket message
 * ({@code WEB-HANDLER-STRICTBODY-5}); the build does not refuse it there.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}: only the build-time handler reads it.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface StrictBody {}

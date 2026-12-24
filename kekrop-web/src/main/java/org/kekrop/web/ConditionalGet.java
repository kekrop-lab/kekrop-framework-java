package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares that the annotated route may answer {@code 304 Not Modified} ({@code WEB-RESPONSE-16}).
 *
 * <p>The framework neither computes an entity tag nor reads {@code If-None-Match}: the route does both. It
 * answers {@code 304} by returning {@link Response#notModified(String) Response.notModified(entityTag)},
 * typically after {@link EntityTags#matches(String, String)} confirms that the request's
 * {@code If-None-Match} matches the tag it computed. Any other return value is answered like that of an
 * ordinary route. A route returning an {@link Outcome} carries the not-modified response in
 * {@link Outcome#ok(Response)}.
 *
 * <p>Where the annotation is legal (a {@link Get @Get} or {@link Head @Head} route whose declared return type
 * is {@code Response<T>}, or {@code Outcome<T, R>} with a body type; not {@code Outcome<Void, R>}, whose
 * success has no representation to compare) and what the generated code does with it are decided by
 * {@code kekrop-web-handler}, not by this module.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface ConditionalGet {}

package org.kekrop.web;

import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declared on a consumer's own marker annotation, naming the {@link Interceptor} implementation that
 * serves it and, optionally, the ordering constraint it imposes ({@code WEB-INTERCEPTOR-6}).
 *
 * <p><b>Why this sits on the marker's own declaration, and not on the interceptor implementation
 * class — direction matters here, not merely which type carries the annotation.</b> Walk the lookup
 * {@code kekrop-web-handler} actually performs: it is dispatched on a controller class or method,
 * reads off whichever marker annotations are present (e.g. {@code @Secured}), and must resolve, from
 * each one, the interceptor that serves it. The one name already in hand at that point is the
 * <b>marker's</b> own qualified name — read directly off the controller, which was already being
 * visited. Fetching that marker's own declaration is then a single {@code Context.neighbor(exact
 * qName)} call, and {@code @Intercepts} is read off it structurally, exactly like any other
 * annotation. Placing {@code @Intercepts} on the interceptor instead would point the lookup backward:
 * the interceptor's qualified name is not a fact the walk has at that point, nothing enumerates every
 * class to search for one carrying a given marker, and accumulating such an index ahead of time is
 * exactly what {@code kekrop-web-handler}'s own design forbids — no shared mutable state between
 * handlers, which the engine's single-pass, no-lookahead walk could not order correctly in any case.
 *
 * <p><b>One marker, one interceptor — now a structural guarantee, not a build-time rule to enforce.</b>
 * A declaration carries at most one instance of a non-repeatable annotation, so a marker's own {@code
 * @Intercepts} can only ever name a single interceptor; two interceptors claiming the same marker is
 * therefore not a state the language allows a consumer to write, rather than a mistake
 * {@code kekrop-web-handler} must detect after the fact.
 *
 * <p><b>Ordering.</b> {@link #after()} names the marker annotations of interceptors that must run
 * before the one this declaration names, when both apply to the same request — relative ordering only
 * ({@code WEB-INTERCEPTOR-10}); see {@link #after()}.
 *
 * <p><b>Legal on an annotation-type declaration.</b> {@link ElementType#TYPE} already covers this: an
 * annotation type is a kind of interface declaration, and the JLS does not narrow {@code TYPE} to
 * exclude it. {@code @Intercepts} is therefore placed exactly like any other {@code @Target(TYPE)}
 * annotation, just on a declaration that happens to itself be {@code @interface}.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface Intercepts {

    /**
     * The {@link Interceptor} implementation that serves the marker annotation this declaration is
     * placed on.
     *
     * @return the serving interceptor implementation
     */
    Class<? extends Interceptor<?>> value();

    /**
     * The marker annotations of interceptors that must run before the one this declaration names, when
     * both apply to the same request. An entry naming no loaded interceptor's own marker is vacuously
     * satisfied. The default ({@code {}}) means no ordering constraint.
     *
     * @return the relative-order targets, empty when there is no constraint
     */
    Class<? extends Annotation>[] after() default {};
}

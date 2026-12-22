package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Attaches human prose to a controller class, a route handler method, a route handler method's
 * parameter, or a DTO field, for the generated API documentation ({@code WEB-DOC-3}).
 *
 * <p>A documentation annotation carries ONLY what cannot be derived: prose and examples. Everything
 * structural (path, verb, parameter source, mandatory-ness, statuses) is derived at build time and
 * never repeated here ({@code WEB-DOC-3}). {@link #value()} is prose, nothing else.
 *
 * <p><b>Four placements, one meaning</b> ({@code WEB-DOC-4}): a controller class, a route handler
 * method, a route handler method's parameter, and a DTO field (plain or record component).
 *
 * <p><b>{@link ElementType#RECORD_COMPONENT}.</b> {@code kekrop-web-handler}'s OpenAPI
 * generator reads a record's own component annotations from {@code RECORD_COMPONENT} bytecode metadata
 * (the engine's {@code kekrop-bytecode} module) — a plain {@code FIELD} target alone never reaches
 * that metadata. Since {@link #value()} is also declared applicable to {@code FIELD}, javac additionally
 * propagates a component-site {@code @Doc} onto the record's own compiler-generated backing field, its
 * accessor, and its canonical constructor parameter — this annotation makes no distinction between those
 * copies; only the {@code RECORD_COMPONENT} one is read by the OpenAPI generator.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target({
    ElementType.TYPE,
    ElementType.METHOD,
    ElementType.PARAMETER,
    ElementType.FIELD,
    ElementType.RECORD_COMPONENT
})
@Retention(RetentionPolicy.CLASS)
public @interface Doc {

    /**
     * The human-readable prose describing the annotated class, method, parameter or field.
     *
     * @return the documentation text
     */
    String value();
}

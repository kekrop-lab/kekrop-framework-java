package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a specimen value for one DTO field, shown in the generated API documentation ({@code WEB-DOC-5}).
 *
 * <p><b>Build-checked, exactly like {@link Query#def()}.</b> {@link #value()} is parsed at build time
 * against the field's own declared type; an unparseable value fails the build ({@code WEB-DOC-5}). The
 * parser lives in {@code kekrop-web-handler}, not in this annotation.
 *
 * <p><b>Why it carries no name and applies to one field, never a whole endpoint.</b> Unlike {@link
 * Doc @Doc}, {@code @Example} answers only "what does a legitimate value of this field look like" —
 * one specimen per field, not a named, multi-example scenario spanning a whole request or response
 * body. There are no named multi-examples per endpoint: they would need an annotation carrying a whole
 * JSON document as one escaped string.
 *
 * <p><b>{@link ElementType#RECORD_COMPONENT}.</b> A record's own component is a DTO field
 * exactly like a plain class's declared field; {@code kekrop-web-handler}'s OpenAPI generator
 * reads a record component's annotations from {@code RECORD_COMPONENT} bytecode metadata (the engine's
 * {@code kekrop-bytecode} module), which only javac's own component-to-field/accessor/parameter
 * propagation reaches when {@code RECORD_COMPONENT} itself is a declared target — a plain {@code FIELD}
 * target alone places the annotation only on the record's compiler-generated backing field, never on the
 * component. javac still also copies a component-site {@code @Example} onto that backing field, since
 * {@link #value()} stays applicable to {@code FIELD} too; this annotation makes no distinction between
 * the two copies, only the {@code RECORD_COMPONENT} one is read by the OpenAPI generator.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.CLASS)
public @interface Example {

    /**
     * The specimen value for the annotated field, as a string parsed at build time against the
     * field's own declared type.
     *
     * @return the example value, in its build-time-parseable string form
     */
    String value();
}

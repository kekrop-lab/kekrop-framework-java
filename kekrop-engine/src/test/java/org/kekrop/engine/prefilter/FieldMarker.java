package org.kekrop.engine.prefilter;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation used by the probe-first pre-filter oracle. It is placed on a
 * <b>field</b> (see {@link FieldMarkedTarget}) so the scanner tests pin that {@code AnnotationProbe}
 * surfaces a member-level annotation, not only a class-level one — the conservative pre-filter scans
 * all declaration sites, so a handled annotation on a field must still select the class.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the scanner
 * matches it <b>by name</b> through the Class-File API and never classloads it ({@code CLASS} retention would work
 * too, {@code RUNTIME} just removes any doubt about its presence in the {@code .class} file).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface FieldMarker {}

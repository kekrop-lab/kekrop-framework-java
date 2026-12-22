package org.kekrop.engine.ext;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The trigger annotation for the {@code java.lang.Object}-owned external-call end-to-end oracle,
 * owned by {@link ObjectOwnedCallHandler}. A class carrying it gains a generated {@code toString()} override
 * whose body is {@code super.toString()}, so it becomes one of the run's <b>changed</b> entries written back
 * at the end of the pass.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine matches it
 * <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ObjectOwnedCallFeature {}

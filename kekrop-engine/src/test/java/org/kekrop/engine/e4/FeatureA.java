package org.kekrop.engine.e4;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the run-scoped {@code ClassWorld} oracle, owned by
 * {@link AddAlphaHandler}. A class carrying it is edited (gains {@code alpha()}), so it becomes one of
 * the run's <b>changed</b> entries that must be written back at the end of the pass.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface FeatureA {}

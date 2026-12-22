package org.kekrop.engine.e4.read;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the change-tracking guard, owned by {@link ReadAccumulatedHandler}.
 * <p>
 * Its handler runs <b>after</b> the {@code alpha()}-adding handler and <b>only reads</b>
 * {@link org.kekrop.engine.Context#currentClass()} (the accumulated state) — it never requests a builder.
 * It exists to pin that observing the accumulated model does not, by itself, mark a class changed.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine matches
 * it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface FeatureReadAfter {}

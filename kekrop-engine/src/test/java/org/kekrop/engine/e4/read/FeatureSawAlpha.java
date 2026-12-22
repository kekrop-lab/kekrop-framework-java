package org.kekrop.engine.e4.read;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the accumulated-read oracle, owned by {@link ObserveAlphaHandler}.
 * <p>
 * The handler that owns it runs <b>after</b> the {@code alpha()}-adding handler and only edits the class
 * if it observes that earlier edit through {@link org.kekrop.engine.Context#currentClass()} — so a class
 * carrying this annotation alongside {@code @FeatureA} is the probe for whether {@code currentClass()}
 * reflects an earlier handler's accumulated additions.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine matches
 * it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface FeatureSawAlpha {}

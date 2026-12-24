package org.kekrop.engine.relocate;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The trigger annotation for the <b>relocate-body-to-helper</b> tests, shared by the
 * three scenario handlers ({@link RelocateBodyToHelperHandler}, {@link RelocateCollisionHandler},
 * {@link RelocateSoleMethodHandler}). Each test stages exactly one carrying fixture and registers exactly
 * one handler, so the shared annotation never cross-fires.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface RelocateFeature {}

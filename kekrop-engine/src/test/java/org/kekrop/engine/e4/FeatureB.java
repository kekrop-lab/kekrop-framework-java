package org.kekrop.engine.e4;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A second test feature annotation for the run-scoped {@code ClassWorld} oracle, owned by
 * {@link AddBetaHandler}. It exists so a <b>different</b> class than {@link FeatureA}'s target can be
 * edited in the same run, proving the run-scoped entry map accumulates more than one changed entry.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface FeatureB {}

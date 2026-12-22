package org.kekrop.engine.ext;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The trigger annotation for the external-call write-back end-to-end oracle, owned by
 * {@link ExternalCallHandler}. A class carrying it is edited (gains the generated method that invokes the
 * three external-call kinds), so it becomes one of the run's <b>changed</b> entries written back at the
 * end of the pass.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine matches
 * it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ExternalCallFeature {}

package org.kekrop.engine.unmodelled;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/**
 * A test feature annotation placeable on a method or constructor and meta-annotated with
 * {@link KekropTrigger}, so the engine recognizes it as a trigger by the marker's name in its bytecode.
 */
@KekropTrigger
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.CONSTRUCTOR})
public @interface MethodTrigger {}

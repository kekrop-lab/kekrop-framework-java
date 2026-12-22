package org.kekrop.engine.e4;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the run-scoped {@code ClassWorld} oracle whose handler
 * ({@link ReadOnlyHandler}) <b>matches but only reads</b> — it calls {@code currentClass()} and never
 * {@code editClass()}. A class carrying it is <i>selected</i> (a handler runs) yet <b>not changed</b>,
 * so it must stay byte-for-byte identical: the engine writes back only the entries whose builder was
 * actually mutated, even when other entries in the same run were changed.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ReadOnlyFeature {}

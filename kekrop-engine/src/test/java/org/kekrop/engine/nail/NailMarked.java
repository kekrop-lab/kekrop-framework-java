package org.kekrop.engine.nail;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the end-to-end nail: it marks a class that {@link NailHandler}
 * must react to. It stands in for a real feature annotation (e.g. {@code @Loggable}).
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it, so {@code CLASS} retention would also
 * work — {@code RUNTIME} just removes any doubt about its presence in the {@code .class} file.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface NailMarked {}

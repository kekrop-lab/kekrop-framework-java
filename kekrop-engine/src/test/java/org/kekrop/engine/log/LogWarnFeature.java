package org.kekrop.engine.log;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the engine-run wiring oracle, owned by
 * {@link LogWarnHandler}: a class carrying it makes the handler run and call {@code ctx.log().warn(...)},
 * proving a handler observes the SAME {@link org.kekrop.engine.EngineLog} instance
 * {@link org.kekrop.engine.KekropEngine#run} injected into this run's {@code Context}.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface LogWarnFeature {}

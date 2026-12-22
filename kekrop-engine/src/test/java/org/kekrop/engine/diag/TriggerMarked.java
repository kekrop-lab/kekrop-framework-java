package org.kekrop.engine.diag;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/**
 * A test feature annotation for the unhandled-trigger diagnostic: it is itself meta-annotated with
 * {@link KekropTrigger}, so its compiled {@code .class} carries the trigger marker that the engine reads
 * (by FQN string {@code "org.kekrop.api.KekropTrigger"}, never classloaded) to recognize it as a Kekrop
 * trigger annotation.
 * <p>
 * The diagnostic fires for a class carrying this annotation when <b>no</b> loaded handler owns it: the
 * engine's cheap-path early-exit then emits exactly one WARN naming this annotation's FQN. {@code kekrop-api}
 * is on the engine's <b>test</b> classpath only (the production engine references the marker by string), so
 * {@link KekropTrigger} is resolvable here for the fixture, while the production invariant — no compile
 * dependency on {@code kekrop-api} — stands.
 * <p>
 * Retention is {@code RUNTIME} so this annotation is unambiguously present in the target's compiled
 * bytecode and the probe surfaces it; the engine matches it by name through the Class-File API and never classloads it.
 */
@KekropTrigger
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface TriggerMarked {}

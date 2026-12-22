package org.kekrop.sample;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A second trigger annotation of the sample feature pair, used only to shake down
 * {@code kekrop-maven-plugin}'s handling of a handler that creates a <b>brand-new</b> class via
 * {@code Context.createClass(String)} — as opposed to {@link Sample}, whose handler only edits the
 * annotated class in place. The acceptance sandbox this drives ({@code src/it/unclean-rerun-create-class})
 * proves a real Maven build survives two consecutive {@code generate} passes with no intervening
 * {@code clean} even when a handler's output is a from-scratch class the compiler never produced (the
 * on-disk collision {@code createClass}/{@code registerResource} otherwise reject unconditionally, since
 * {@code kekrop-maven-plugin}'s own {@code PristineStore} never protects a file it never saw before
 * this plugin's own first run).
 * <p>
 * Same shape as {@link Sample}: lives in the <b>light</b> half of the pair, {@code RUNTIME} retention so it
 * is unambiguously present in the compiled bytecode, {@code TYPE} target — the engine matches it by name
 * through the Class-File API and never classloads it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface SampleCreate {}

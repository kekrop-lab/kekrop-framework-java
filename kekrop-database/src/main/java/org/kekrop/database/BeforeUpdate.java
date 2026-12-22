package org.kekrop.database;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method to run immediately before this entity is updated (entity lifecycle
 * hooks).
 *
 * <p><b>Signature.</b> Declared on a plain instance method taking **exactly one parameter, of the
 * declaring entity's own type**; {@code this} is the new state about to be written, and the parameter
 * is a typed snapshot of this entity's state as of the last synchronisation with the database (the last
 * read or successful write) — <b>not</b> necessarily what is currently in the row: a concurrent writer
 * having changed the row in the meantime is a separate concern (optimistic locking), which a
 * hook must not try to answer.
 *
 * <p>Hook inheritance: {@code DATABASE-INHERITANCE-12}.
 *
 * <p>Declarations only: {@code DATABASE-HOOKS-5}.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}: the runtime never reads this annotation — a build-time
 * handler normalizes it once, the same convention as every other structural annotation in this module.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface BeforeUpdate {}

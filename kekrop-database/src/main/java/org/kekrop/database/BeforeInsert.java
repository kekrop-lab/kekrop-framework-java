package org.kekrop.database;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method to run immediately before this entity is inserted (entity lifecycle
 * hooks).
 *
 * <p><b>Signature.</b> Declared on a plain instance method taking **no parameters**; {@code this} is
 * the new entity about to be inserted. Typical use: stamping a {@code createdAt}-style field before the
 * row is written.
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
public @interface BeforeInsert {}

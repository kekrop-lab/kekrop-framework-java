package org.kekrop.database.handler.fixture.foreign;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An annotation merely NAMED {@code Table}, from a package that is not {@code org.kekrop.database}: the
 * engine matches annotation types by qualified name, so the database handler must not handle it (fact
 * DATABASE-HANDLER-VALIDATION-16).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface Table {}

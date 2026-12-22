package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** A look-alike: an array of trigger annotations that {@link Tag} does not name as its container. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.CONSTRUCTOR})
public @interface TagArray {
    Tag[] value();
}

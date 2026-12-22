package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** A package-private look-alike that {@link HiddenTag} does not name. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@interface HiddenTagArray {
    HiddenTag[] value();
}

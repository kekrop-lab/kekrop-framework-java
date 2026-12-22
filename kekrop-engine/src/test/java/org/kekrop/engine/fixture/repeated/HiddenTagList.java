package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The package-private container of {@link HiddenTag}. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@interface HiddenTagList {
    HiddenTag[] value();
}

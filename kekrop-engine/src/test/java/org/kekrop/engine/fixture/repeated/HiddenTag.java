package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/** A package-private repeatable trigger. */
@KekropTrigger
@Repeatable(HiddenTagList.class)
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@interface HiddenTag {
    String value();
}

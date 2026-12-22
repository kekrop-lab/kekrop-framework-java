package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/** A public repeatable trigger with a package-private container. */
@KekropTrigger
@Repeatable(ShyTagList.class)
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ShyTag {
    String value();
}

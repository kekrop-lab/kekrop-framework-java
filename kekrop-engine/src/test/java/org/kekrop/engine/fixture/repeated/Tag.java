package org.kekrop.engine.fixture.repeated;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/** A repeatable trigger annotation; its container carries no marker, as javac containers do not. */
@KekropTrigger
@Repeatable(Tag.List.class)
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.CONSTRUCTOR})
public @interface Tag {

    String value();

    /** The container javac wraps a repeated {@link Tag} in. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.METHOD, ElementType.CONSTRUCTOR})
    @interface List {
        Tag[] value();
    }
}

package org.kekrop.engine.ctor;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The trigger annotation for the constructor-resolver write-back oracle: a class carrying it
 * gets one generated method whose body constructs a {@link MapConsumer} (see the handlers in this
 * package for which shape each half exercises).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ConstructorCheckFeature {}

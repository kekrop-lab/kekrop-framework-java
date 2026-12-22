package org.kekrop.maven.fixture.failedrun;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Trigger of the engine-output scenarios: a class carrying it is handled by {@link OutputsHandler}. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface OutputsTrigger {}

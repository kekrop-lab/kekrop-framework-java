package org.kekrop.maven.fixture.rerun;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Trigger of the rebuild-without-clean oracle: a class carrying it makes {@link RerunHandler} create a
 * companion class, register a resource and edit the annotated class itself.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface RerunTrigger {}

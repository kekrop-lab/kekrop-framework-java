package org.kekrop.engine.runstate;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Feature annotation owned by {@link RunStateHandlerA} (run-scoped state oracle). */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface RunStateFeatureA {}

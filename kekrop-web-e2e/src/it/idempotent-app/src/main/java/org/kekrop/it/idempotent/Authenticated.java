package org.kekrop.it.idempotent;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.kekrop.web.Intercepts;

/** Marks the route parameter that receives the {@link Caller} {@link CallerInterceptor} produces. */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.CLASS)
@Intercepts(CallerInterceptor.class)
public @interface Authenticated {
}

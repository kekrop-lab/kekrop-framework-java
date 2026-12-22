package org.kekrop.it.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.kekrop.web.Intercepts;

/**
 * A consumer's own marker annotation for {@link SecuredInterceptor}: placed on a route
 * handler method's parameter, it threads that interceptor's produced value (the caller's own identity)
 * in — proving both halves of the interceptor mechanism, the produced-value path and (on refusal) the
 * thrown-exception path.
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.CLASS)
@Intercepts(SecuredInterceptor.class)
public @interface Secured {
}

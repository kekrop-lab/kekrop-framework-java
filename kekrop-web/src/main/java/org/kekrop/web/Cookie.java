package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Binds one method of a {@link CookieGroup @CookieGroup} interface to an inbound cookie ({@code WEB-GROUP-4}).
 *
 * <p><b>Inbound only</b> ({@code WEB-GROUP-11}): the bound value is a plain {@code String}. The outbound
 * half is the distinct {@link ResponseCookie}, attached through {@link Response#cookie
 * Response.cookie(...)}; it is not named {@code Cookie} to avoid the collision with this annotation.
 *
 * <p><b>Naming.</b> {@link #value()} defaults to {@code ""}, meaning "derive the cookie name from the
 * declaring method's own name" — deriving it is {@code kekrop-web-handler}'s build-time concern,
 * not this annotation's; an explicit value overrides the derivation.
 *
 * <p><b>Optionality.</b> A method is mandatory unless it is {@code @Nullable} ({@code WEB-GROUP-8}).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface Cookie {

    /**
     * The cookie name this method reads; {@code ""} (the default) means "derive it from the declaring
     * method's own name". An explicit value overrides the derivation.
     *
     * @return the cookie name, or {@code ""} to derive it
     */
    String value() default "";
}

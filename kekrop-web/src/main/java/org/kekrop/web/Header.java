package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Binds one method of a {@link HeaderGroup @HeaderGroup} interface to an inbound request header
 * ({@code WEB-GROUP-3}).
 *
 * <p><b>Naming.</b> {@link #value()} defaults to {@code ""}, meaning "derive the header name from the
 * declaring method's own name" — deriving it (including the usual {@code Kebab-Case} HTTP header
 * spelling) is {@code kekrop-web-handler}'s build-time concern, not this annotation's; an
 * explicit value overrides the derivation.
 *
 * <p><b>Optionality.</b> A method other than a {@code List} one is mandatory unless it is
 * {@code @Nullable} ({@code WEB-GROUP-8}); a {@code List} method is never mandatory, an absent header
 * gives an empty list. There is no build-time default for a header, unlike {@link Query#def()}: a
 * missing header and an empty header value are distinct client-observable facts
 * ({@code WEB-GROUP-3}).
 *
 * <p><b>Member type.</b> A {@code String} member receives the whole header value; a {@code List}
 * member receives the items split at every unquoted comma and is only for list-shaped headers such as
 * {@code Accept-Language}, never for {@code User-Agent} or a date, whose value may itself contain a comma
 * ({@code WEB-GROUP-3}, {@code WEB-GROUP-14}). The build does not check the header name against this rule.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface Header {

    /**
     * The request header this method reads; {@code ""} (the default) means "derive it from the
     * declaring method's own name". An explicit value overrides the derivation.
     *
     * @return the header name, or {@code ""} to derive it
     */
    String value() default "";
}

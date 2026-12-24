package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Binds one method of a {@link QueryGroup @QueryGroup} interface to a query-string key ({@code WEB-GROUP-2}).
 *
 * <p><b>Naming.</b> {@link #value()} defaults to {@code ""}, meaning "derive the query key from the
 * declaring method's own name, unchanged" — deriving it is {@code kekrop-web-handler}'s build-time
 * concern, not this annotation's; an explicit value overrides the derivation. Unlike
 * {@code kekrop-database}'s column-name derivation, there is no snake_case transform here: a query key
 * is not a physical schema identifier.
 *
 * <p><b>Optionality.</b> A method other than a {@code List<T>} one is mandatory unless it is
 * {@code @Nullable} or {@link #def()} supplies a default ({@code WEB-GROUP-8}); {@link #def()} is
 * parsed at build time against the method's return type, so {@code def = "abc"} on an {@code int}-returning method is a build error.
 *
 * <p><b>Repeated keys.</b> A method returning {@code List<T>} reads every occurrence of the key
 * ({@code WEB-GROUP-9}). Such a method is never mandatory: an absent key gives an empty list, and
 * {@link #def()} is not applied to it.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface Query {

    /**
     * Sentinel value of {@link #def()} meaning "no default was declared" — distinct from an actual
     * empty-string default, which a consumer may legitimately want. Mirrors the {@code -1} sentinel
     * {@code kekrop-database}'s {@code Attribute} uses for its own "not specified" parameters, adapted
     * to a {@code String}-typed member.
     */
    String NO_DEFAULT = "\u0000";

    /**
     * The query-string key this method reads; {@code ""} (the default) means "derive it from the
     * declaring method's own name". An explicit value overrides the derivation.
     *
     * @return the query-string key, or {@code ""} to derive it
     */
    String value() default "";

    /**
     * The default value used when this query key is absent from the request, parsed at build time
     * against the declaring method's own return type. {@link #NO_DEFAULT} (the default) means "no
     * default" — the key is then mandatory unless the method's return type is {@code @Nullable} or a
     * {@code List<T>}. A {@code List<T>} method ignores this value.
     *
     * @return the default value, or {@link #NO_DEFAULT} if none
     */
    String def() default NO_DEFAULT;
}

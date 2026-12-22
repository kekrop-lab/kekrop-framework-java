package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Documents one response header in the generated OpenAPI document ({@code WEB-DOC-16}). A header set
 * imperatively ({@link Response#header(String, String)}, {@link KekropWebException#header(String, String)})
 * cannot be derived by the build, so it is declared here.
 *
 * <p><b>Documentation only, no runtime effect.</b> The generated dispatcher never reads this annotation
 * and what is sent on the wire is unchanged; retained at {@link RetentionPolicy#CLASS} like {@link Doc}.
 *
 * <p><b>Two placements.</b> On a route method returning {@link Response}, the header documents the
 * operation's success response. On a {@link KekropWebException} subclass, it documents the error response
 * of the status that class resolves to, in every operation listing it.
 *
 * <p>How the declarations are collected and which misuse fails the build is the generator's behaviour:
 * see {@code WEB-HANDLER-OPENAPI-14}, {@code WEB-HANDLER-OPENAPI-16} and {@code WEB-HANDLER-OPENAPI-17}.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.CLASS)
@Repeatable(ResponseHeaders.class)
public @interface ResponseHeader {

    /**
     * The header name, an RFC 7230 token other than {@code Content-Type} (ignoring case). Must be unique,
     * ignoring case, among the declarations on one method or one class; a violation fails the build
     * ({@code WEB-HANDLER-OPENAPI-17}).
     *
     * @return the header name
     */
    String name();

    /**
     * The prose describing the header; empty means the Header Object carries no {@code description}.
     *
     * @return the documentation text
     */
    String doc() default "";

    /**
     * The value type, a scalar or an enum as for a query parameter; mapped to the header's schema
     * ({@code WEB-HANDLER-OPENAPI-12}). A DTO, a collection or any other type fails the build.
     *
     * @return the value type
     */
    Class<?> type() default String.class;

    /**
     * Whether the response always carries the header. A claim for the reader of the document only: the
     * build does not check that the code sets the header. Where several exceptions of one status are
     * documented together, the shared header is {@code required} only when every one of them declares
     * it as required ({@code WEB-HANDLER-OPENAPI-14}).
     *
     * @return {@code true} when the header is always present
     */
    boolean required() default true;

    /**
     * A specimen value parsed against {@link #type()} at build time; empty means no {@code example}.
     *
     * @return the example in its string form
     */
    String example() default "";
}

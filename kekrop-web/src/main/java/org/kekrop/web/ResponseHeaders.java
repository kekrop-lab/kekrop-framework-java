package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The container javac writes when {@link ResponseHeader} is repeated two or more times on one element.
 * Never written by hand: a single {@link ResponseHeader} is not wrapped, and the build reads the
 * declarations of both forms alike ({@code WEB-DOC-16}).
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.CLASS)
public @interface ResponseHeaders {

    /**
     * The repeated declarations, in source order.
     *
     * @return the declarations
     */
    ResponseHeader[] value();
}

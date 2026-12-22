package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the HTTP status code a route handler method returns on its <b>success</b> path ({@code
 * WEB-RESPONSE-1}).
 *
 * <p>Success and failure are the only two response paths; the success code is always known at build
 * time ({@code WEB-RESPONSE-1}).
 *
 * <p><b>Never on {@link Response}.</b> {@link Response} deliberately carries no status of its own
 * (body and headers only) — a status on the response object as well as here would let the two
 * disagree; this annotation is the single place a success status is declared.
 *
 * <p>A {@code @Nullable} method returning {@code null} answers {@code 404} whatever this annotation
 * names ({@code WEB-RESPONSE-2}).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface Status {

    /**
     * The HTTP status code returned on this method's success path.
     *
     * @return the success status code
     */
    int value();
}

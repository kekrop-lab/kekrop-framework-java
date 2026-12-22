package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares an optional path prefix for every route on the annotated controller class ({@code WEB-ROUTE-2}).
 *
 * <p>{@code @Route} is placed on the controller class, once; each route method's own {@link Get
 * @Get}/{@link Post @Post}/{@link Put @Put}/{@link Patch @Patch}/{@link Delete @Delete}/{@link Options
 * @Options}/{@link Head @Head} path is joined onto this prefix (joining is normalized: a trailing
 * slash on either side is not significant). A controller with no routing needs at all has no need for
 * this annotation either — {@link #value()} defaults to {@code ""}, meaning "no prefix", so a
 * controller may omit {@code @Route} entirely and let its verb annotations carry the whole path.
 *
 * <p>Not itself a build-time trigger: the verb annotations carry {@link org.kekrop.api.KekropTrigger
 * @KekropTrigger}, so a bare {@code @Route} with no route method is invisible to the build
 * ({@code WEB-ROUTE-3}). A controller may omit {@code @Route} entirely.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.CLASS)
public @interface Route {

    /**
     * The path prefix joined onto every route method's own path on this class. {@code ""} (the
     * default) means "no prefix" — each route method's path is used as-is.
     *
     * @return the path prefix, or {@code ""} for none
     */
    String value() default "";
}

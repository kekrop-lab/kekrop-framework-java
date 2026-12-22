package org.kekrop.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/**
 * Declares a route handled by the annotated method for the HTTP {@code GET} verb ({@code WEB-ROUTE-1}).
 *
 * <p>{@code HEAD}, {@code OPTIONS} and {@code 405} are generated from the whole route table
 * ({@code WEB-ROUTE-6}); a consumer's own {@link Head @Head} or {@link Options @Options} cancels the
 * automatic answer.
 *
 * <p><b>Path joining.</b> {@link #value()} is joined onto the controller class's own {@link Route
 * @Route} prefix, if any; the joining and matching rules are {@code WEB-ROUTE-5}.
 *
 * <p><b>Repeatable — path and verb aliases.</b> Several route annotations are allowed on one method:
 * {@code @Get("/a") @Get("/b")} serves the same method under two paths (a path alias), and stacking a
 * different verb annotation on the same method (e.g. {@code @Get} next to {@code @Post}) serves it
 * under both verbs (a verb alias). This annotation is therefore {@link Repeatable @Repeatable} via its
 * own {@link List} container.
 *
 * <p>Carries {@link KekropTrigger @KekropTrigger}: the reliably-present marker that lets the engine's
 * forgotten-handler-dependency diagnostic recognize a controller method as a build-time codegen
 * trigger, and (together with every sibling verb annotation) is what the annotation scanner's cheap
 * pre-filter actually keys on to select a controller class for processing — {@link Route @Route}
 * itself, being optional and class-level, does not carry this marker (see its own javadoc).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}; only build-time handlers read it ({@code WEB-STRUCTURE-4}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
@Repeatable(Get.List.class)
@KekropTrigger
public @interface Get {

    /**
     * This route's own path, joined onto the controller class's {@link Route @Route} prefix (if any).
     * {@code ""} (the default) means "no additional segment" — the route is exactly the class prefix.
     *
     * @return this route's own path
     */
    String value() default "";

    /**
     * The implicit container {@link Repeatable @Repeatable} requires for {@link Get @Get} to be
     * placed more than once on the same method. Never written by hand — the compiler synthesizes its
     * use from repeated {@code @Get} annotations.
     */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.CLASS)
    @interface List {

        /**
         * The repeated {@link Get @Get} annotations.
         *
         * @return the repeated annotations
         */
        Get[] value();
    }
}

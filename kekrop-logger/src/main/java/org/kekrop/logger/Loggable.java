package org.kekrop.logger;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/**
 * Marks a method for automatic logging (LOGGER-ANNOTATION-1 to LOGGER-ANNOTATION-4).
 *
 * <p>This is a Kekrop feature annotation: at build time the {@code LoggableHandler} injects a static
 * {@link KekropLogger} into the declaring class and wraps the annotated method's body. The annotation
 * itself carries no runtime behavior. Applicable to methods only; all four parameters are optional.
 */
@Target({ElementType.METHOD})
@Retention(RetentionPolicy.CLASS)
@KekropTrigger
public @interface Loggable {

    /**
     * Whether the method's argument values are included in the log output.
     *
     * @return {@code true} to log arguments; {@code false} to omit them
     */
    boolean args() default false;

    /**
     * Whether the method's execution time is measured and logged on exit.
     *
     * @return {@code true} to log the elapsed duration; {@code false} to skip it
     */
    boolean duration() default true;

    /**
     * Whether the method's return value is logged.
     *
     * @return {@code true} to log the return value; {@code false} to omit it
     */
    boolean result() default false;

    /**
     * The {@link LogLevel} at which the generated log statements are emitted.
     *
     * @return the log level to use
     */
    LogLevel level() default LogLevel.INFO;
}

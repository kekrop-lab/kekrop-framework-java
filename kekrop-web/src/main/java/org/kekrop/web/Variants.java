package org.kekrop.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a {@code sealed} interface a tagged union of its permitted subtypes ({@code WEB-VARIANTS-1}).
 *
 * <p>{@link #by()} is the JSON name of the discriminator property: a JSON string property that sits in
 * the same JSON object as the members of the selected variant ({@code WEB-VARIANTS-4}). There is one
 * discriminator per JSON object; a consumer that needs two keys joins them into one tag.
 *
 * <p>The closed set of the union is exactly the interface's permitted subtypes, each a record annotated
 * with {@link Variant}; a payload selects a variant only through its tag, never through a class name
 * ({@code WEB-VARIANTS-3}). Tags are non-blank, distinct within one union and matched exactly,
 * case-sensitively ({@code WEB-VARIANTS-5}).
 *
 * <p>The build-time refusal of a union that breaks this contract belongs to {@code kekrop-web-handler}
 * and the run-time binding of a payload to a variant to {@code kekrop-web-core}
 * ({@code WEB-VARIANTS-6}).
 *
 * <p>Retained at {@link RetentionPolicy#RUNTIME}, unlike the other annotations of this module: the JSON
 * mapper of {@code kekrop-web-core} reads DTOs reflectively at run time ({@code WEB-STRUCTURE-4}).
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Variants {

    /**
     * The JSON name of the discriminator property. It is declared once on the interface, so every variant
     * shares it and a payload names its variant the same way wherever the union occurs. It is not a member
     * of any variant record: it is written in front of the record's own members and consumed when the
     * payload is read.
     *
     * <p>A blank name, or a name equal to the JSON name of a member of a variant record, fails the build of
     * the application ({@code kekrop-web-handler}).
     *
     * @return the discriminator property name
     */
    String by();
}

package org.kekrop.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Gives one record its tag within a tagged union; put on each record permitted by a {@link Variants}
 * interface ({@code WEB-VARIANTS-2}).
 *
 * <p>A tag is an arbitrary non-blank string (a dotted code such as {@code set.strength} is allowed),
 * distinct within one union and matched exactly, case-sensitively ({@code WEB-VARIANTS-5}).
 *
 * <p>Retained at {@link RetentionPolicy#RUNTIME}, unlike the other annotations of this module: the JSON
 * mapper of {@code kekrop-web-core} reads DTOs reflectively at run time ({@code WEB-STRUCTURE-4}).
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Variant {

    /**
     * The tag of this variant: the value the discriminator property of a payload holds to select this record,
     * and the value written for it. The tag is the wire name of the variant, so renaming the record class
     * does not change the payload.
     *
     * <p>A blank tag, or a tag repeated within one union, fails the build of the application
     * ({@code kekrop-web-handler}).
     *
     * @return the tag
     */
    String value();
}

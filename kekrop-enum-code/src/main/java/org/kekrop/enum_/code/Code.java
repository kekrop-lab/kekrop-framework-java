package org.kekrop.enum_.code;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Names the code of an enum constant, the external form of the constant that differs from its Java name.
 *
 * <p>Contract (read by the feature that meets the enum; this annotation checks nothing itself):
 * <ul>
 *   <li>The code of an enum constant is its {@code @Code} value, or its Java name when it has no
 *       {@code @Code}; an enum without any {@code @Code} is therefore unchanged.</li>
 *   <li>Within one enum the codes must be distinct and non-blank. A blank code, or two constants with one
 *       code, is an error, including a {@code @Code} value equal to the Java name of another, unannotated
 *       constant. The error is raised at build time by the feature that reads the enum.</li>
 *   <li>A code is matched exactly (case-sensitive). A constant whose code differs from its Java name is
 *       recognised only by its code, never by its Java name.</li>
 *   <li>On a field that is not a constant of an enum the annotation has no effect; a reading feature
 *       ignores it.</li>
 * </ul>
 *
 * <p>Retained at runtime so that reflective readers, such as the Jackson mapper of the web runtime, see it
 * on the constant.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Code {

    /**
     * The code of the annotated enum constant; there is no default, so every use states it explicitly.
     *
     * @return the code, which must be non-blank and distinct within its enum
     */
    String value();
}

package org.kekrop.enum_.code;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Test;

// Pins ENUM-CODE-ANNOTATION-1
// Pins ENUM-CODE-ANNOTATION-2
// Pins ENUM-CODE-ANNOTATION-3
class CodeTest {

    enum Trick {
        @Code("sleightOfHand")
        SLEIGHT,
        PLAIN
    }

    @Test
    void targetsExactlyFields() {
        Target target = Code.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.FIELD);
    }

    @Test
    void isRetainedAtRuntime() {
        Retention retention = Code.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.RUNTIME);
    }

    @Test
    void isDocumentedWithOneValueMemberAndNoDefault() throws NoSuchMethodException {
        assertThat(Code.class.isAnnotationPresent(Documented.class)).isTrue();
        assertThat(Code.class.getDeclaredMethods()).hasSize(1);
        assertThat(Code.class.getDeclaredMethod("value").getReturnType()).isEqualTo(String.class);
        assertThat(Code.class.getDeclaredMethod("value").getDefaultValue()).isNull();
    }

    @Test
    void annotatedConstantExposesItsValueReflectively() throws NoSuchFieldException {
        Code code = Trick.class.getField("SLEIGHT").getAnnotation(Code.class);

        assertThat(code).isNotNull();
        assertThat(code.value()).isEqualTo("sleightOfHand");
        assertThat(Trick.class.getField("PLAIN").getAnnotation(Code.class)).isNull();
    }
}

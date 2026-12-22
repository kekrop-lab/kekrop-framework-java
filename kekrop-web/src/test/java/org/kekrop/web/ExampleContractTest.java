package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @Example}.
 *
 * <p>Pins {@code WEB-DOC-2}.
 */
@DisplayName("@Example contract")
class ExampleContractTest {

    @Test
    @DisplayName("is targeted only at FIELD and RECORD_COMPONENT, never a whole endpoint")
    void isTargetedOnlyAtFieldAndRecordComponent() {
        Target target = Example.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value())
                .containsExactlyInAnyOrder(ElementType.FIELD, ElementType.RECORD_COMPONENT);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Example.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares only String value() with no default")
    void declaresOnlyAMandatoryStringValue() throws NoSuchMethodException {
        Method value = Example.class.getDeclaredMethod("value");

        assertThat(Example.class.getDeclaredMethods()).hasSize(1);
        assertThat(value.getReturnType()).isEqualTo(String.class);
        assertThat(value.getDefaultValue()).isNull();
    }
}

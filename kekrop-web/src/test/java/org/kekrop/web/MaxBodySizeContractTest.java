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
 * Bucket-A contract oracle for {@code @MaxBodySize} — the per-route request-body size cap override.
 *
 * <p>Pins {@code WEB-BODY-9}.
 */
@DisplayName("@MaxBodySize contract")
class MaxBodySizeContractTest {

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = MaxBodySize.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = MaxBodySize.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("value() is mandatory (no default) and long-typed")
    void valueHasNoDefault() throws NoSuchMethodException {
        Method value = MaxBodySize.class.getDeclaredMethod("value");

        assertThat(value.getDefaultValue()).isNull();
        assertThat(value.getReturnType()).isEqualTo(long.class);
    }

    @Test
    @DisplayName("declares exactly one member")
    void declaresExactlyOneMember() {
        assertThat(MaxBodySize.class.getDeclaredMethods()).hasSize(1);
    }
}

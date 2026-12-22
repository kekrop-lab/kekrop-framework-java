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
 * Bucket-A contract oracle for {@code @ErrorCode} — the failure-path machine-readable code annotation,
 * placed on an exception class. Mirrors {@link StatusCodeContractTest}, the identical
 * shape for {@code @StatusCode}.
 *
 * <p>Pins {@code WEB-ERROR-2}, {@code WEB-ERROR-3}.
 */
@DisplayName("@ErrorCode contract")
class ErrorCodeContractTest {

    @Test
    @DisplayName("is targeted only at TYPE")
    void isTargetedOnlyAtType() {
        Target target = ErrorCode.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.TYPE);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = ErrorCode.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("value() is mandatory (no default)")
    void valueHasNoDefault() throws NoSuchMethodException {
        Method value = ErrorCode.class.getDeclaredMethod("value");

        assertThat(value.getDefaultValue()).isNull();
        assertThat(value.getReturnType()).isEqualTo(String.class);
    }

    @Test
    @DisplayName("declares exactly one member")
    void declaresExactlyOneMember() {
        assertThat(ErrorCode.class.getDeclaredMethods()).hasSize(1);
    }

    @Test
    @DisplayName("is not @Inherited, so a subclass must redeclare it")
    void isNotInherited() {
        assertThat(ErrorCode.class.isAnnotationPresent(java.lang.annotation.Inherited.class))
                .isFalse();
    }
}

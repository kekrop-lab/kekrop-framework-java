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
 * Bucket-A contract oracle for {@code @Status} — the success-path status annotation, distinct from
 * {@link StatusCode @StatusCode} ({@code StatusCodeContractTest} owns that one).
 *
 * <p>Pins {@code WEB-RESPONSE-3}.
 */
@DisplayName("@Status contract")
class StatusContractTest {

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = Status.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Status.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("value() is mandatory (no default)")
    void valueHasNoDefault() throws NoSuchMethodException {
        Method value = Status.class.getDeclaredMethod("value");

        assertThat(value.getDefaultValue()).isNull();
        assertThat(value.getReturnType()).isEqualTo(int.class);
    }

    @Test
    @DisplayName("declares exactly one member")
    void declaresExactlyOneMember() {
        assertThat(Status.class.getDeclaredMethods()).hasSize(1);
    }
}

package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @OnMessage}.
 *
 * <p>Pins {@code WEB-SOCKET-3}.
 */
@DisplayName("@OnMessage contract")
class OnMessageContractTest {

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = OnMessage.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = OnMessage.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("value() has no default (the type-discriminator label is always explicit)")
    void valueHasNoDefault() throws NoSuchMethodException {
        assertThat(OnMessage.class.getDeclaredMethods()).hasSize(1);
        assertThat(OnMessage.class.getDeclaredMethod("value").getDefaultValue()).isNull();
    }

    @Test
    @DisplayName("value() is the String label")
    void valueIsAStringLabel() throws NoSuchMethodException {
        assertThat(OnMessage.class.getDeclaredMethod("value").getReturnType())
                .isEqualTo(String.class);
    }
}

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
 * Bucket-A contract oracle for {@code @Header}.
 *
 * <p>Pins {@code WEB-GROUP-3}.
 */
@DisplayName("@Header contract")
class HeaderContractTest {

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = Header.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Header.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("value() defaults to \"\", and there is no def() member")
    void valueDefaultsToEmptyAndNoDefaultMember() throws NoSuchMethodException {
        Method value = Header.class.getDeclaredMethod("value");

        assertThat(value.getDefaultValue()).isEqualTo("");
        assertThat(Header.class.getDeclaredMethods()).hasSize(1);
    }
}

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
 * Bucket-A contract oracle for the inbound {@code @Cookie} annotation — distinct from {@link
 * ResponseCookie}, the outbound value type ({@code ResponseCookieContractTest} owns that one).
 *
 * <p>Pins {@code WEB-GROUP-4}.
 */
@DisplayName("@Cookie contract")
class CookieContractTest {

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = Cookie.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Cookie.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("value() defaults to \"\"")
    void valueDefaultsToEmpty() throws NoSuchMethodException {
        Method value = Cookie.class.getDeclaredMethod("value");

        assertThat(value.getDefaultValue()).isEqualTo("");
    }

    @Test
    @DisplayName("declares only value() and is a different type from the outbound ResponseCookie")
    void declaresOnlyValueAndIsNotTheOutboundType() {
        assertThat(Cookie.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactly("value");
        assertThat(Cookie.class).isNotEqualTo(ResponseCookie.class);
    }
}

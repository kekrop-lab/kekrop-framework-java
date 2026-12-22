package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.api.KekropTrigger;

/**
 * Bucket-A contract oracle for {@code @Idempotent} — the method-level qualifier that makes a
 * {@code @Post} or {@code @Patch} route replay-safe through the {@code Idempotency-Key} header.
 *
 * <p>The retention is {@code CLASS}, so the annotation is never read by reflection here; only its declared
 * shape is checked, and the CLASS-retained annotations it might carry are read from its class file.
 */
// Pins WEB-IDEMPOTENT-1
@DisplayName("@Idempotent contract")
class IdempotentContractTest {

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = Idempotent.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Idempotent.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName(
            "is not repeatable and does not carry @KekropTrigger: it qualifies a route a verb annotation declares")
    void isNotRepeatableAndNotATrigger() {
        assertThat(Idempotent.class.getAnnotation(Repeatable.class)).isNull();
        // KekropTrigger is CLASS-retained: reflection cannot see it, so the class file is read.
        assertThat(
                        ClassFileAnnotations.find(
                                ClassFileAnnotations.onType(Idempotent.class), KekropTrigger.class))
                .isNull();
    }

    @Test
    @DisplayName("required() is a boolean that defaults to true")
    void requiredDefaultsToTrue() throws NoSuchMethodException {
        Method required = Idempotent.class.getDeclaredMethod("required");

        assertThat(required.getReturnType()).isEqualTo(boolean.class);
        assertThat(required.getDefaultValue()).isEqualTo(true);
    }

    @Test
    @DisplayName("keep() is a String that defaults to PT24H")
    void keepDefaultsToTwentyFourHours() throws NoSuchMethodException {
        Method keep = Idempotent.class.getDeclaredMethod("keep");

        assertThat(keep.getReturnType()).isEqualTo(String.class);
        assertThat(keep.getDefaultValue()).isEqualTo("PT24H");
    }

    @Test
    @DisplayName("requestFingerprint() is a boolean that defaults to true")
    void requestFingerprintDefaultsToTrue() throws NoSuchMethodException {
        Method requestFingerprint = Idempotent.class.getDeclaredMethod("requestFingerprint");

        assertThat(requestFingerprint.getReturnType()).isEqualTo(boolean.class);
        assertThat(requestFingerprint.getDefaultValue()).isEqualTo(true);
    }

    @Test
    @DisplayName("declares exactly the three members required, keep and requestFingerprint")
    void declaresExactlyThreeMembers() {
        assertThat(Idempotent.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("required", "keep", "requestFingerprint");
    }
}

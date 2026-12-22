package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @DownloadType}: it is looked up by name, so that this test compiles
 * before the annotation exists and fails on its absence, not on a compile error.
 *
 * <p>Pins {@code WEB-DOC-19}.
 */
@DisplayName("@DownloadType contract")
class DownloadTypeContractTest {

    private static final String NAME = "org.kekrop.web.DownloadType";

    @SuppressWarnings("unchecked")
    @NotNull
    private static Class<? extends Annotation> downloadType() {
        try {
            Class<?> type = Class.forName(NAME);
            assertThat(type.isAnnotation()).as("%s is an annotation type", NAME).isTrue();
            return (Class<? extends Annotation>) type;
        } catch (ClassNotFoundException e) {
            return fail("the annotation %s does not exist".formatted(NAME), e);
        }
    }

    @Test
    @DisplayName("is targeted at METHOD and nothing else")
    void isTargetedAtMethodOnly() {
        Target target = downloadType().getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention, so the runtime never reads it")
    void hasClassRetention() {
        Retention retention = downloadType().getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("is not repeatable")
    void isNotRepeatable() {
        Class<? extends Annotation> type = downloadType();

        assertThat(type.getAnnotation(Repeatable.class)).isNull();
    }

    @Test
    @DisplayName("declares exactly one member, String[] value(), with no default")
    void declaresOneMandatoryStringArrayValue() throws NoSuchMethodException {
        Class<? extends Annotation> type = downloadType();
        Method value = type.getDeclaredMethod("value");

        assertThat(type.getDeclaredMethods()).hasSize(1);
        assertThat(value.getReturnType()).isEqualTo(String[].class);
        assertThat(value.getDefaultValue()).isNull();
    }
}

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

/**
 * Bucket-A contract oracle for {@code @ResponseHeader} and its {@code @Repeatable} container
 * {@code @ResponseHeaders}.
 *
 * <p>Pins {@code WEB-DOC-16}, {@code WEB-ERROR-12}.
 */
@DisplayName("@ResponseHeader contract")
class ResponseHeaderContractTest {

    @Test
    @DisplayName("is targeted at METHOD and TYPE and nothing else")
    void isTargetedAtMethodAndType() {
        Target target = ResponseHeader.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactlyInAnyOrder(ElementType.METHOD, ElementType.TYPE);
    }

    @Test
    @DisplayName("has CLASS retention, so the runtime never reads it")
    void hasClassRetention() {
        Retention retention = ResponseHeader.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("is repeatable through the ResponseHeaders container")
    void isRepeatableThroughTheResponseHeadersContainer() {
        Repeatable repeatable = ResponseHeader.class.getAnnotation(Repeatable.class);

        assertThat(repeatable).isNotNull();
        assertThat(repeatable.value()).isEqualTo(ResponseHeaders.class);
    }

    @Test
    @DisplayName(
            "the ResponseHeaders container holds ResponseHeader[] value() and has CLASS retention")
    void containerHoldsAnArrayOfResponseHeaderAndHasClassRetention() throws NoSuchMethodException {
        Method value = ResponseHeaders.class.getDeclaredMethod("value");
        Retention retention = ResponseHeaders.class.getAnnotation(Retention.class);

        assertThat(ResponseHeaders.class.getDeclaredMethods()).hasSize(1);
        assertThat(value.getReturnType()).isEqualTo(ResponseHeader[].class);
        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("name() is mandatory, with no default")
    void nameIsMandatory() throws NoSuchMethodException {
        Method name = ResponseHeader.class.getDeclaredMethod("name");

        assertThat(name.getReturnType()).isEqualTo(String.class);
        assertThat(name.getDefaultValue()).isNull();
    }

    @Test
    @DisplayName(
            "doc() defaults to empty, type() to String.class, required() to true and example() to empty")
    void optionalMembersCarryTheirDefaults() throws NoSuchMethodException {
        Method doc = ResponseHeader.class.getDeclaredMethod("doc");
        Method type = ResponseHeader.class.getDeclaredMethod("type");
        Method required = ResponseHeader.class.getDeclaredMethod("required");
        Method example = ResponseHeader.class.getDeclaredMethod("example");

        assertThat(doc.getReturnType()).isEqualTo(String.class);
        assertThat(doc.getDefaultValue()).isEqualTo("");
        assertThat(type.getReturnType()).isEqualTo(Class.class);
        assertThat(type.getDefaultValue()).isEqualTo(String.class);
        assertThat(required.getReturnType()).isEqualTo(boolean.class);
        assertThat(required.getDefaultValue()).isEqualTo(true);
        assertThat(example.getReturnType()).isEqualTo(String.class);
        assertThat(example.getDefaultValue()).isEqualTo("");
    }

    @Test
    @DisplayName("declares exactly the five members name, doc, type, required and example")
    void declaresExactlyFiveMembers() {
        assertThat(ResponseHeader.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("name", "doc", "type", "required", "example");
    }

    @Test
    @DisplayName(
            "KekropTooManyRequestsException declares @ResponseHeader(name = \"Retry-After\") with a prose doc")
    void tooManyRequestsDeclaresRetryAfter() {
        var onType = ClassFileAnnotations.onType(KekropTooManyRequestsException.class);

        ClassFileAnnotations.Applied applied =
                ClassFileAnnotations.find(onType, ResponseHeader.class);

        assertThat(applied)
                .as("@ResponseHeader applied to KekropTooManyRequestsException")
                .isNotNull();
        assertThat(applied.values()).containsEntry("name", "Retry-After");
        assertThat(applied.values().get("doc")).isInstanceOf(String.class);
        assertThat((String) applied.values().get("doc")).isNotBlank();
    }
}

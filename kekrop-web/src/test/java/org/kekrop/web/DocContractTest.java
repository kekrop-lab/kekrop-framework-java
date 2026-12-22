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
 * Bucket-A contract oracle for {@code @Doc}.
 *
 * <p>Pins {@code WEB-DOC-1}.
 */
@DisplayName("@Doc contract")
class DocContractTest {

    @Test
    @DisplayName(
            "is targeted at TYPE, METHOD, PARAMETER, FIELD and RECORD_COMPONENT and nothing else")
    void isTargetedAtTheFiveDocumentableElements() {
        Target target = Doc.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value())
                .containsExactlyInAnyOrder(
                        ElementType.TYPE,
                        ElementType.METHOD,
                        ElementType.PARAMETER,
                        ElementType.FIELD,
                        ElementType.RECORD_COMPONENT);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Doc.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares only String value() with no default")
    void declaresOnlyAMandatoryStringValue() throws NoSuchMethodException {
        Method value = Doc.class.getDeclaredMethod("value");

        assertThat(Doc.class.getDeclaredMethods()).hasSize(1);
        assertThat(value.getReturnType()).isEqualTo(String.class);
        assertThat(value.getDefaultValue()).isNull();
    }
}

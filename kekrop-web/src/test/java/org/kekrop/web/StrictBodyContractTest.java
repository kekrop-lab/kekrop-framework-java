package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @StrictBody}.
 *
 * <p>Pins {@code WEB-BODY-13}.
 */
@DisplayName("@StrictBody contract")
class StrictBodyContractTest {

    @Test
    @DisplayName("is targeted only at TYPE")
    void isTargetedOnlyAtType() {
        Target target = StrictBody.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.TYPE);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = StrictBody.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares no members (pure marker)")
    void declaresNoMembers() {
        assertThat(StrictBody.class.getDeclaredMethods()).isEmpty();
    }

    @Test
    @DisplayName("is an annotation type")
    void isAnAnnotation() {
        assertThat(StrictBody.class.isAnnotation()).isTrue();
    }
}

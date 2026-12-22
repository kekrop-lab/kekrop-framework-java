package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@code @Body}.
 *
 * <p>Pins {@code WEB-BODY-1}.
 */
@DisplayName("@Body contract")
class BodyContractTest {

    @Test
    @DisplayName("is targeted only at PARAMETER")
    void isTargetedOnlyAtParameter() {
        Target target = Body.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.PARAMETER);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = Body.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares no members (pure marker)")
    void declaresNoMembers() {
        assertThat(Body.class.getDeclaredMethods()).isEmpty();
    }
}

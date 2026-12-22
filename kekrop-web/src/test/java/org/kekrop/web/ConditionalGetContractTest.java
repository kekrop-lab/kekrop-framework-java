package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Bucket-A contract oracle for {@code @ConditionalGet}. */
// Pins WEB-RESPONSE-16
@DisplayName("@ConditionalGet contract")
class ConditionalGetContractTest {

    @Test
    @DisplayName("is targeted only at METHOD")
    void isTargetedOnlyAtMethod() {
        Target target = ConditionalGet.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }

    @Test
    @DisplayName("has CLASS retention")
    void hasClassRetention() {
        Retention retention = ConditionalGet.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares no members")
    void declaresNoMembers() {
        assertThat(ConditionalGet.class.getDeclaredMethods()).isEmpty();
    }
}

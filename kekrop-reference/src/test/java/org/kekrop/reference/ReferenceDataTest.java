package org.kekrop.reference;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ReferenceData")
class ReferenceDataTest {

    // Pins REFERENCE-CONTRACT-3
    @Test
    @DisplayName("applies to types only, is retained at CLASS and declares no member")
    void targetRetentionAndNoMembers() {
        Target target = ReferenceData.class.getAnnotation(Target.class);
        Retention retention = ReferenceData.class.getAnnotation(Retention.class);

        assertThat(ReferenceData.class.isAnnotation()).isTrue();
        assertThat(target).as("@Target is declared explicitly").isNotNull();
        assertThat(target.value()).containsExactly(ElementType.TYPE);
        assertThat(retention).as("@Retention is declared explicitly").isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
        assertThat(ReferenceData.class.getDeclaredMethods())
                .as("the annotation declares no member")
                .isEmpty();
    }
}

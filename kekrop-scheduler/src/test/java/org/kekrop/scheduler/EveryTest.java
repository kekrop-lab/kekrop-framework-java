package org.kekrop.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("@Every")
class EveryTest {

    // Pins: SCHEDULER-ANNOTATION-1
    @Test
    @DisplayName("targets methods only and is kept in the class file but not at runtime")
    void targetAndRetention() {
        assertThat(Every.class.getAnnotation(Target.class).value())
                .containsExactly(ElementType.METHOD);
        assertThat(Every.class.getAnnotation(Retention.class).value())
                .isEqualTo(RetentionPolicy.CLASS);
    }

    // Pins: SCHEDULER-ANNOTATION-1 SCHEDULER-ANNOTATION-2
    @Test
    @DisplayName(
            "has the int members days, hours, minutes defaulting to 0 and atHour, atMinute defaulting to -1")
    void membersAndDefaults() throws Exception {
        for (String name : new String[] {"days", "hours", "minutes"}) {
            Method member = Every.class.getDeclaredMethod(name);
            assertThat(member.getReturnType()).isEqualTo(int.class);
            assertThat(member.getDefaultValue()).as(name).isEqualTo(0);
        }
        for (String name : new String[] {"atHour", "atMinute"}) {
            Method member = Every.class.getDeclaredMethod(name);
            assertThat(member.getReturnType()).isEqualTo(int.class);
            assertThat(member.getDefaultValue()).as(name).isEqualTo(-1);
        }
        assertThat(Every.class.getDeclaredMethods()).hasSize(5);
    }

    // Pins: SCHEDULER-ANNOTATION-5
    @Test
    @DisplayName("carries the @KekropTrigger marker (CLASS retention: read from the class file)")
    void isAKekropTrigger() throws Exception {
        // The marker has CLASS retention, so reflection cannot see it; its descriptor appears in
        // the class
        // file's constant pool only because @Every is annotated with it.
        try (InputStream in = Every.class.getResourceAsStream("Every.class")) {
            assertThat(in).isNotNull();
            assertThat(new String(in.readAllBytes(), StandardCharsets.ISO_8859_1))
                    .contains("Lorg/kekrop/api/KekropTrigger;");
        }
    }
}

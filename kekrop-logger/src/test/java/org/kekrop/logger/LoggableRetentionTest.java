package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pins LOGGER-ANNOTATION-1. */
class LoggableRetentionTest {

    @Test
    @DisplayName("@Loggable is explicitly declared with CLASS retention")
    void loggableHasClassRetention() {
        Retention retention = Loggable.class.getAnnotation(Retention.class);

        assertThat(retention).isNotNull();
        assertThat(retention.value()).isEqualTo(RetentionPolicy.CLASS);
    }
}

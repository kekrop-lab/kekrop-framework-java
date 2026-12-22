package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The upper bound of {@code wait-timeout-seconds}: PostgreSQL's {@code lock_timeout} is an int of
 * milliseconds, so a longer wait would only fail on the first request under load. The bound fails startup
 * instead, naming the key and the raw value, in the loader and in the config record alike.
 */
// Pins WEB-IDEMPOTENCY-CONFIG-2
@DisplayName("KekropIdempotencyConfig: the bounds of wait-timeout-seconds")
class KekropIdempotencyConfigBoundsTest {

    private static final String ENV_WAIT = "WEB_IDEMPOTENCY_WAIT_TIMEOUT_SECONDS";

    private static KekropIdempotencyConfig loadWith(String value) {
        return KekropIdempotencyConfigLoader.load(
                KekropIdempotencyConfigBoundsTest.class.getClassLoader(), Map.of(ENV_WAIT, value));
    }

    @Test
    @DisplayName(
            "the upper bound is 2147483 seconds, the whole seconds of PostgreSQL's largest lock_timeout")
    void upperBoundIsTheWholeSecondsOfTheLargestLockTimeout() {
        assertThat(KekropIdempotencyConfig.MAX_WAIT_TIMEOUT_SECONDS).isEqualTo(2_147_483);
        assertThat(KekropIdempotencyConfig.MAX_WAIT_TIMEOUT_SECONDS * 1000L)
                .isLessThanOrEqualTo(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("1 and 2147483 are accepted")
    void boundaryValuesAreAccepted() {
        assertThat(loadWith("1").waitTimeoutSeconds()).isEqualTo(1);
        assertThat(loadWith("2147483").waitTimeoutSeconds()).isEqualTo(2_147_483);
    }

    @Test
    @DisplayName(
            "a value above the bound, or too large for an int, fails startup naming the key and the value")
    void tooLargeValueFailsNamingTheKeyAndTheValue() {
        for (String tooLarge :
                List.of("2147484", "3000000000", String.valueOf(Integer.MAX_VALUE))) {
            assertThatThrownBy(() -> loadWith(tooLarge))
                    .as("wait-timeout-seconds = '%s'", tooLarge)
                    .isInstanceOf(KekropIdempotencyException.class)
                    .hasMessageContaining("wait-timeout-seconds")
                    .hasMessageContaining(tooLarge);
        }
    }

    @Test
    @DisplayName("the config record refuses a wait above the bound too, naming the key")
    void recordRefusesAWaitAboveTheBound() {
        assertThatThrownBy(() -> new KekropIdempotencyConfig(null, 2_147_484, 60))
                .isInstanceOf(KekropIdempotencyException.class)
                .hasMessageContaining("wait-timeout-seconds")
                .hasMessageContaining("2147484");
    }
}

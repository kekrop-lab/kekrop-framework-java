package org.kekrop.monitor.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.kekrop.monitor.KekropMonitorException;

/**
 * Oracle for {@link KekropMonitorConfig}'s own compact-constructor validation: a nonsense
 * port or a non-positive check timeout must fail at construction, naming the offending value.
 */
class KekropMonitorConfigTest {

    @Test
    void defaultsMatchTheDocumentedConstants() {
        KekropMonitorConfig config = KekropMonitorConfig.defaults();

        assertThat(config.enabled()).isEqualTo(KekropMonitorConfig.DEFAULT_ENABLED);
        assertThat(config.port()).isEqualTo(KekropMonitorConfig.DEFAULT_PORT);
        assertThat(config.checkTimeoutSeconds())
                .isEqualTo(KekropMonitorConfig.DEFAULT_CHECK_TIMEOUT_SECONDS);
    }

    // Pins: MONITOR-CONFIG-1
    @Test
    void defaultsAreEnabledOnPort8081WithATwoSecondCheckTimeout() {
        KekropMonitorConfig config = KekropMonitorConfig.defaults();

        assertThat(config.enabled()).isTrue();
        assertThat(config.port()).isEqualTo(8081);
        assertThat(config.checkTimeoutSeconds()).isEqualTo(2);
        assertThat(KekropMonitorConfig.DEFAULT_ENABLED).isTrue();
        assertThat(KekropMonitorConfig.DEFAULT_PORT).isEqualTo(8081);
        assertThat(KekropMonitorConfig.DEFAULT_CHECK_TIMEOUT_SECONDS).isEqualTo(2);
    }

    // Pins: MONITOR-CONFIG-2
    @Test
    void acceptsPortZeroAsAnEphemeralPortRequest() {
        assertThatCode(() -> new KekropMonitorConfig(true, 0, 2)).doesNotThrowAnyException();
    }

    // Pins: MONITOR-CONFIG-2
    @Test
    void acceptsTheUpperBoundOfTheValidPortRange() {
        assertThatCode(() -> new KekropMonitorConfig(true, 65535, 2)).doesNotThrowAnyException();
    }

    // Pins: MONITOR-CONFIG-2
    @Test
    void rejectsANegativePort() {
        assertThatThrownBy(() -> new KekropMonitorConfig(true, -1, 2))
                .isInstanceOf(KekropMonitorException.class)
                .hasMessageContaining("port")
                .hasMessageContaining("-1");
    }

    // Pins: MONITOR-CONFIG-2
    @Test
    void rejectsAPortAboveTheValidRange() {
        assertThatThrownBy(() -> new KekropMonitorConfig(true, 65536, 2))
                .isInstanceOf(KekropMonitorException.class)
                .hasMessageContaining("port")
                .hasMessageContaining("65536");
    }

    // Pins: MONITOR-CONFIG-3
    @Test
    void rejectsAZeroCheckTimeout() {
        assertThatThrownBy(() -> new KekropMonitorConfig(true, 8081, 0))
                .isInstanceOf(KekropMonitorException.class)
                .hasMessageContaining("checkTimeoutSeconds");
    }

    // Pins: MONITOR-CONFIG-3
    @Test
    void rejectsANegativeCheckTimeout() {
        assertThatThrownBy(() -> new KekropMonitorConfig(true, 8081, -5))
                .isInstanceOf(KekropMonitorException.class)
                .hasMessageContaining("checkTimeoutSeconds");
    }
}

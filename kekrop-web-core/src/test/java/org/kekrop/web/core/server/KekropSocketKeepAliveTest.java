package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The values a {@link KekropSocketKeepAlive} takes, and the default of
 * {@link KekropSocketHandler#keepAlive()}.
 *
 * <p>Pins {@code WEB-CORE-KEEPALIVE-1}, {@code WEB-CORE-KEEPALIVE-2}.
 */
@DisplayName("The keep-alive of a socket, as a value")
class KekropSocketKeepAliveTest {

    @ParameterizedTest(name = "interval {0}, timeout {1}, code {2}")
    @CsvSource({"1, 1, 1000", "1, 1, 3000", "30, 10, 4999", "2147483647, 2147483647, 4000"})
    @DisplayName("whole seconds from 1 and a server close code are kept as given")
    void acceptedValuesAreKept(int interval, int pongTimeout, int closeCode) {
        KekropSocketKeepAlive keepAlive =
                new KekropSocketKeepAlive(interval, pongTimeout, closeCode);

        assertThat(keepAlive.intervalSeconds()).isEqualTo(interval);
        assertThat(keepAlive.pongTimeoutSeconds()).isEqualTo(pongTimeout);
        assertThat(keepAlive.closeCode()).isEqualTo(closeCode);
    }

    @ParameterizedTest(name = "interval {0}, timeout {1}, code {2}")
    @CsvSource({
        "0, 1, 4000",
        "-1, 1, 4000",
        "-2147483648, 1, 4000",
        "1, 0, 4000",
        "1, -1, 4000",
        "1, -2147483648, 4000",
        "1, 1, -1",
        "1, 1, 0",
        "1, 1, 999",
        "1, 1, 1001",
        "1, 1, 1005",
        "1, 1, 1006",
        "1, 1, 2999",
        "1, 1, 5000"
    })
    @DisplayName("any other value is refused where the keep-alive is built")
    void otherValuesAreRefused(int interval, int pongTimeout, int closeCode) {
        assertThatThrownBy(() -> new KekropSocketKeepAlive(interval, pongTimeout, closeCode))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a handler that does not override keepAlive asks for none")
    void aHandlerAsksForNoneByDefault() {
        KekropSocketHandler handler =
                new KekropSocketHandler() {
                    @Override
                    public void onOpen(
                            @NotNull KekropSocketConnection connection,
                            @NotNull KekropWebRequest request) {}

                    @Override
                    public void onMessage(
                            @NotNull KekropSocketConnection connection, @NotNull String message) {}

                    @Override
                    public void onClose(@NotNull KekropSocketConnection connection) {}
                };

        assertThat(handler.keepAlive()).isNull();
    }
}

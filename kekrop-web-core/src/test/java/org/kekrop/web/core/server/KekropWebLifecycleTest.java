package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.net.Socket;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The oracle for WEB-CORE-SERVER-6's own claim: {@link KekropWeb#prepare(KekropWebConfig, ClassLoader)}
 * builds the server WITHOUT opening the port, and {@link KekropWeb#open()} is the one step that actually
 * starts accepting connections — the split {@code KekropWebModule} relies on ({@code
 * init()}/{@code started()} respectively). Verified directly against the socket, not inferred from
 * reading the Jetty call sequence.
 *
 * <p>Pins {@code WEB-CORE-SERVER-3}, {@code WEB-CORE-SERVER-4}, {@code WEB-CORE-SERVER-5}.
 */
class KekropWebLifecycleTest {

    private KekropWeb web;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.stop();
        }
    }

    private static @NotNull KekropWebConfig ephemeralPortConfig() {
        return KekropWebConfig.builder().port(0).build();
    }

    @Test
    void prepareBuildsTheServerWithoutOpeningThePort() {
        web =
                KekropWeb.prepare(
                        ephemeralPortConfig(), Thread.currentThread().getContextClassLoader());

        // Jetty's own ServerConnector reports -1 for "never opened" (verified against its source:
        // the
        // field defaults to -1 and is only ever assigned a real value once accept-channel setup,
        // which
        // only happens as part of Server#start(), has actually run) - never a coincidental 0 or a
        // not-yet-resolved ephemeral value.
        assertThat(web.port()).isEqualTo(-1);
    }

    @Test
    void openActuallyStartsAcceptingConnections() throws Exception {
        web =
                KekropWeb.prepare(
                        ephemeralPortConfig(), Thread.currentThread().getContextClassLoader());
        web.open();

        assertThat(web.port()).isPositive();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", web.port()), 2000);
            assertThat(socket.isConnected()).isTrue();
        }
    }

    private static @NotNull KekropWebConfig configOnPort(int port) {
        return KekropWebConfig.builder().port(port).build();
    }

    /** A lifecycle bean whose start or stop fails once, added to the Jetty server the facade built. */
    private static final class FailingLifeCycle
            extends org.eclipse.jetty.util.component.AbstractLifeCycle {
        private final boolean failOnStart;
        private final java.util.concurrent.atomic.AtomicBoolean armed =
                new java.util.concurrent.atomic.AtomicBoolean(true);

        private FailingLifeCycle(boolean failOnStart) {
            this.failOnStart = failOnStart;
        }

        @Override
        protected void doStart() {
            if (failOnStart && armed.getAndSet(false)) {
                throw new IllegalStateException("deliberate start failure");
            }
        }

        @Override
        protected void doStop() {
            if (!failOnStart && armed.getAndSet(false)) {
                throw new IllegalStateException("deliberate stop failure");
            }
        }
    }

    private static void addBeanToTheJettyServer(@NotNull KekropWeb target, @NotNull Object bean)
            throws Exception {
        java.lang.reflect.Field field = KekropWeb.class.getDeclaredField("server");
        field.setAccessible(true);
        ((org.eclipse.jetty.server.Server) field.get(target)).addBean(bean);
    }

    private static void assertNothingListensOn(int port) {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> {
                            try (Socket socket = new Socket()) {
                                socket.connect(new InetSocketAddress("localhost", port), 1000);
                            }
                        })
                .isInstanceOf(java.io.IOException.class);
    }

    @Test
    void startReturnsARunningInstanceThatLogsItsPortAndCloseStopsIt() {
        CapturingLog log = new CapturingLog();
        KekropWeb started = KekropWeb.start(ephemeralPortConfig());
        int port = started.port();

        assertThat(port).isPositive();
        assertThat(log.infos).contains("kekrop-web listening on port " + port + ".");
        started.close();

        assertNothingListensOn(port);
    }

    @Test
    void stopStopsTheServerAndPrepareThenOpenIsTheSameAsStart() throws Exception {
        int port;
        try (KekropWeb prepared = KekropWeb.prepare(ephemeralPortConfig())) {
            prepared.open();
            port = prepared.port();
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("localhost", port), 2000);
            }

            prepared.stop();
        }

        assertNothingListensOn(port);
    }

    @Test
    void aBindCollisionNamesThePortAndBothLikelyCollisionShapes() {
        try (KekropWeb first = KekropWeb.start(ephemeralPortConfig())) {
            int taken = first.port();

            try (KekropWeb second = KekropWeb.prepare(configOnPort(taken))) {
                org.assertj.core.api.Assertions.assertThatThrownBy(second::open)
                        .isInstanceOf(org.kekrop.web.core.KekropWebCoreException.class)
                        .hasMessageContaining(String.valueOf(taken))
                        .hasMessageContaining("already bound")
                        .hasMessageContaining("KekropWebModule")
                        .hasMessageContaining("another, unrelated process");
            }
        }
    }

    @Test
    void anyOtherStartupFailureKeepsTheGenericMessageAndTheCause() throws Exception {
        KekropWeb prepared = KekropWeb.prepare(ephemeralPortConfig());
        addBeanToTheJettyServer(prepared, new FailingLifeCycle(true));

        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(prepared::open)
                    .isInstanceOf(org.kekrop.web.core.KekropWebCoreException.class)
                    .hasMessage("kekrop-web failed to start.")
                    .hasCauseInstanceOf(Exception.class);
        } finally {
            try {
                prepared.stop();
            } catch (RuntimeException ignored) {
                // the server never came up cleanly; only releasing what was bound matters here
            }
        }
    }

    @Test
    void aFailingStopIsAKekropWebCoreException() throws Exception {
        KekropWeb started = KekropWeb.prepare(ephemeralPortConfig());
        addBeanToTheJettyServer(started, new FailingLifeCycle(false));
        started.open();

        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(started::stop)
                    .isInstanceOf(org.kekrop.web.core.KekropWebCoreException.class)
                    .hasMessage("kekrop-web failed to stop cleanly.")
                    .hasCauseInstanceOf(Exception.class);
        } finally {
            started.stop();
        }
    }

    @Test
    void addressFailsFastBeforeAnyRuntimeExistsAndFollowsTheLatestPreparedOne() {
        try (KekropWeb stale = KekropWeb.prepare(ephemeralPortConfig())) {
            stale.stop();
        }
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> KekropWeb.address("/game/1"))
                .isInstanceOf(org.kekrop.web.core.KekropWebCoreException.class);

        try (KekropWeb first = KekropWeb.prepare(ephemeralPortConfig());
                KekropWeb second = KekropWeb.prepare(ephemeralPortConfig())) {
            first.stop();

            assertThat(KekropWeb.address("game//x/").address()).isEqualTo("/game/x");

            second.stop();
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> KekropWeb.address("/game/1"))
                    .isInstanceOf(org.kekrop.web.core.KekropWebCoreException.class);
        }
    }
}

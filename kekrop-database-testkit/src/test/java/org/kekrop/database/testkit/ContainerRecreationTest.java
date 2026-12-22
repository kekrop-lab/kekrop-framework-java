package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.net.SocketException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The one-time container recreation of the start-up connect probe, with no Docker and no real time.
 *
 * <p><b>The seam these tests are written against</b> (it does not exist yet; the Coder adds it as a
 * package-private class with no Testcontainers type in it, and {@code TestcontainersPostgres#start}
 * delegates to it with the real launcher, probe target, 60 s deadline, {@code System::nanoTime} and
 * {@code Thread::sleep}):
 * <pre>{@code
 * final class ContainerStart {
 *     static ContainerHandle start(
 *             Supplier<ContainerHandle> launcher,                          // starts one fresh container
 *             Function<ContainerHandle, ConnectProbe.Attempt> probeTarget, // one connect attempt against it
 *             Duration deadline,                                           // per container
 *             LongSupplier nanoClock,
 *             ConnectProbe.Sleeper sleeper);
 * }
 * }</pre>
 * It launches a container and probes it with {@link ConnectProbe#await}. When that fails at the deadline
 * with transport failures only, it closes the container, launches one more and probes that. Any other
 * failure propagates at once, the container closed, with no recreation.
 */
class ContainerRecreationTest {

    private static final @NotNull Duration DEADLINE = Duration.ofSeconds(60);

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName(
            "a first container that only fails transport-wise until the deadline is replaced by one"
                    + " fresh container that connects")
    void recreatesOnceWhenTheFirstContainerResetsEveryConnection() {
        World world = new World(Behaviour.resetting("08006"), Behaviour.connecting());

        Fake started = world.start();

        assertThat(started).isSameAs(world.containers.get(1));
        assertThat(world.containers).as("exactly two containers started").hasSize(2);
        assertThat(world.events)
                .as("the first is stopped before the second starts")
                .containsExactly("start#1", "stop#1", "start#2");
        assertThat(world.time.elapsed())
                .as("the first probe ran to the 60 s deadline")
                .isGreaterThanOrEqualTo(DEADLINE);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName("an IOException cause counts as a transport failure for the recreation too")
    void recreatesOnASocketExceptionCause() {
        World world = new World(Behaviour.resettingBySocket(), Behaviour.connecting());

        try (Fake _ = world.start()) {
            assertThat(world.events).containsExactly("start#1", "stop#1", "start#2");
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName(
            "when both containers fail transport-wise the start fails with the second container's last"
                    + " failure as cause and the first container's last failure suppressed")
    void failsWithTheSecondCauseAndTheFirstSuppressed() {
        World world = new World(Behaviour.resetting("08006"), Behaviour.resetting("08006"));

        Throwable thrown = catchThrowable(world::start);

        assertThat(thrown)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("did not accept a connection within 60 s");
        assertThat(thrown.getCause()).isSameAs(world.containers.get(1).lastFailure);
        assertThat(thrown.getSuppressed()).contains(world.containers.getFirst().lastFailure);
        assertThat(world.containers).hasSize(2);
        assertThat(world.events).containsExactly("start#1", "stop#1", "start#2", "stop#2");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName(
            "a non-transport failure on the first container is one start, an immediate failure and no"
                    + " recreation")
    void aNonTransportFailureDoesNotRecreate() {
        World world = new World(Behaviour.failing("28P01"), Behaviour.connecting());

        Throwable thrown = catchThrowable(world::start);

        assertThat(thrown).isInstanceOf(KekropTestkitException.class);
        assertThat(thrown.getCause()).isSameAs(world.containers.getFirst().lastFailure);
        assertThat(world.containers).as("exactly one start").hasSize(1);
        assertThat(world.time.elapsed()).as("no waiting for a deadline").isZero();
        assertThat(world.events).containsExactly("start#1", "stop#1");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName("a missing driver on the first container is one start and no recreation")
    void aMissingDriverDoesNotRecreate() {
        World world = new World(Behaviour.noDriver(), Behaviour.connecting());

        Throwable thrown = catchThrowable(world::start);

        assertThat(thrown).isInstanceOf(KekropTestkitException.class);
        assertThat(world.containers).hasSize(1);
        assertThat(world.time.elapsed()).isZero();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName(
            "a failing stop of the first container is suppressed and the second container's success"
                    + " stands")
    void aFailingStopOfTheFirstDoesNotMaskTheSuccess() {
        World world = new World(Behaviour.resetting("08006"), Behaviour.connecting());
        world.stopFailsFor(1);

        Fake started = world.start();

        assertThat(started).isSameAs(world.containers.get(1));
        assertThat(world.events).containsExactly("start#1", "stop#1", "start#2");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName(
            "a failing stop of the first container is suppressed onto the failure of the second and"
                    + " never masks it")
    void aFailingStopOfTheFirstDoesNotMaskTheFailure() {
        World world = new World(Behaviour.resetting("08006"), Behaviour.resetting("08006"));
        world.stopFailsFor(1);

        Throwable thrown = catchThrowable(world::start);

        assertThat(thrown)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("did not accept a connection within 60 s");
        assertThat(thrown.getCause()).isSameAs(world.containers.get(1).lastFailure);
        assertThat(thrown.getSuppressed())
                .as("the first container's last failure and the stop failure")
                .contains(world.containers.getFirst().lastFailure, world.stopFailures.getFirst());
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    // "resource" is a false positive: the fakes are closed by the code under test, which the events
    // assertion pins; the failing start() returns no Fake to close here.
    @SuppressWarnings("resource")
    @Test
    @DisplayName(
            "an interrupt during the first container's probe launches no second container: one start,"
                    + " the first stopped, the start fails with the interrupt flag restored")
    void anInterruptDuringTheFirstProbeDoesNotRecreate() {
        World world = new World(Behaviour.resetting("08006"), Behaviour.connecting());
        ConnectProbe.Sleeper interrupted =
                pause -> {
                    throw new InterruptedException("interrupted in the test");
                };

        Throwable thrown;
        boolean flagRestored;
        try {
            thrown = catchThrowable(() -> world.start(interrupted));
        } finally {
            flagRestored = Thread.interrupted();
        }

        assertThat(thrown)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("Interrupted while waiting");
        assertThat(flagRestored).as("the interrupt flag is restored").isTrue();
        assertThat(world.containers).as("exactly one start").hasSize(1);
        assertThat(world.events).containsExactly("start#1", "stop#1");
    }

    /** What one fake container's probe target does on every attempt. */
    private interface Behaviour {

        void connect(@NotNull Fake container) throws SQLException;

        static @NotNull Behaviour connecting() {
            return container -> {};
        }

        static @NotNull Behaviour resetting(@NotNull String sqlState) {
            return container -> {
                throw container.fail(new SQLException("Connection reset", sqlState));
            };
        }

        static @NotNull Behaviour resettingBySocket() {
            return container -> {
                throw container.fail(
                        new SQLException(
                                "The connection attempt failed.",
                                "99999",
                                new SocketException("Connection reset")));
            };
        }

        static @NotNull Behaviour failing(@NotNull String sqlState) {
            return container -> {
                throw container.fail(new SQLException("password authentication failed", sqlState));
            };
        }

        static @NotNull Behaviour noDriver() {
            return container -> {
                throw container.fail(
                        new SQLException(
                                "No suitable driver found for jdbc:postgresql:x", "08001"));
            };
        }
    }

    /** A container handle that records its lifecycle and the last failure its probe target threw. */
    private static final class Fake implements TestcontainersDatabaseProvider.ContainerHandle {

        private final int number;
        private final @NotNull Behaviour behaviour;
        private final @NotNull List<String> events;
        private final @Nullable RuntimeException stopFailure;
        private SQLException lastFailure;

        private Fake(
                int number,
                @NotNull Behaviour behaviour,
                @NotNull List<String> events,
                @Nullable RuntimeException stopFailure) {
            this.number = number;
            this.behaviour = behaviour;
            this.events = events;
            this.stopFailure = stopFailure;
        }

        private @NotNull SQLException fail(@NotNull SQLException failure) {
            lastFailure = failure;
            return failure;
        }

        private void probe() throws SQLException {
            behaviour.connect(this);
        }

        @Override
        public @NotNull ConnectionSettings settings() {
            return new ConnectionSettings("jdbc:fake:" + number, "u", "p");
        }

        @Override
        public void close() {
            events.add("stop#" + number);
            if (stopFailure != null) {
                throw stopFailure;
            }
        }
    }

    /** Two scripted containers, a fake clock that moves only on sleep, and the call under test. */
    private static final class World {

        private final @NotNull List<Behaviour> behaviours;
        private final @NotNull List<Fake> containers = new ArrayList<>();
        private final @NotNull List<String> events = new ArrayList<>();
        private final @NotNull FakeTime time = new FakeTime();
        private final @NotNull List<RuntimeException> stopFailures = new ArrayList<>();

        private World(@NotNull Behaviour first, @NotNull Behaviour second) {
            this.behaviours = List.of(first, second);
            stopFailures.add(null);
            stopFailures.add(null);
        }

        private void stopFailsFor(int number) {
            stopFailures.set(number - 1, new IllegalStateException("cannot stop #" + number));
        }

        private @NotNull Fake launch() {
            int number = containers.size() + 1;
            if (number > behaviours.size()) {
                throw new AssertionError("a third container was started");
            }
            events.add("start#" + number);
            Fake fake =
                    new Fake(
                            number,
                            behaviours.get(number - 1),
                            events,
                            stopFailures.get(number - 1));
            containers.add(fake);
            return fake;
        }

        private @NotNull Fake start() {
            return start(time::sleep);
        }

        private @NotNull Fake start(@NotNull ConnectProbe.Sleeper sleeper) {
            Function<TestcontainersDatabaseProvider.ContainerHandle, ConnectProbe.Attempt> target =
                    handle -> ((Fake) handle)::probe;
            return (Fake)
                    ContainerStart.start(this::launch, target, DEADLINE, time::nanos, sleeper);
        }
    }

    /** A clock that moves only when the probe sleeps. */
    private static final class FakeTime {

        private long nanos;

        private long nanos() {
            return nanos;
        }

        private void sleep(@NotNull Duration pause) {
            nanos += pause.toNanos();
        }

        private @NotNull Duration elapsed() {
            return Duration.ofNanos(nanos);
        }
    }
}

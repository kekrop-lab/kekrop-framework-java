package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Mode 2's own behaviour, with <b>no Docker daemon involved</b>: availability is a classpath question,
 * acquisition hands back what the container reports, release ends the provider's hold and stops nothing, and a container that
 * refuses to start produces a message naming the two things that explain nearly every occurrence.
 *
 * <p>Both package-private seams this drives ({@code ClasspathProbe}, {@code ContainerStarter}) exist for
 * this reason and stay package-private, the route recorded as the sanctioned one — a published
 * artifact does not grow public API for observability.
 *
 * <p>What is deliberately <b>not</b> here: starting a real container. That needs a Docker daemon, which
 * this project's own CI cannot reach yet, and a test
 * that is red wherever docker is absent would be exactly the false negative this module refuses to ship.
 */
class TestcontainersDatabaseProviderTest {

    /** A fresh share per test: JUnit makes a new instance of this class for every test method. */
    private final SharedContainers share = new SharedContainers();

    private static final @NotNull ConnectionSettings STARTED =
            new ConnectionSettings("jdbc:postgresql://localhost:32768/test", "test", "test");

    // Pins DATABASE-TESTKIT-CONTAINERS-1
    @Test
    @DisplayName("availability is the classpath probe's answer, and nothing else")
    void availabilityFollowsTheClasspathProbe() {
        try (TestcontainersDatabaseProvider available =
                provider(name -> true, image -> new StubContainer())) {
            assertThat(available.isAvailable()).isTrue();
        }
        try (TestcontainersDatabaseProvider unavailable =
                provider(name -> false, image -> new StubContainer())) {
            assertThat(unavailable.isAvailable()).isFalse();
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-1
    @Test
    @DisplayName(
            "the probe asks for the PostgreSQL container class, not a core Testcontainers type")
    void theProbeAsksForThePostgresContainer() {
        StringBuilder asked = new StringBuilder();

        try (TestcontainersDatabaseProvider provider =
                provider(
                        name -> {
                            asked.append(name);
                            return false;
                        },
                        image -> new StubContainer())) {
            provider.isAvailable();
        }

        assertThat(asked.toString()).isEqualTo("org.testcontainers.containers.PostgreSQLContainer");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-10
    // Pins DATABASE-TESTKIT-CONTAINERS-15
    @Test
    @DisplayName("acquire() starts the configured image and reports what the container says")
    void acquireStartsTheConfiguredImage() {
        // A unique image per test: containers are shared JVM-wide per image,
        // so a fixed image would let one test's start or failure leak into another's.
        String configured = uniqueImage();
        StringBuilder started = new StringBuilder();
        try (TestcontainersDatabaseProvider provider =
                new TestcontainersDatabaseProvider(
                        configured,
                        name -> true,
                        image -> {
                            started.append(image);
                            return new StubContainer();
                        },
                        share)) {

            assertThat(provider.acquire()).isEqualTo(STARTED);
            assertThat(started.toString()).isEqualTo(configured);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-17
    @Test
    @DisplayName("close() never stops the shared container, and a second close() is a no-op")
    void closeDoesNotStopTheSharedContainer() {
        StubContainer container = new StubContainer();
        TestcontainersDatabaseProvider provider = uniqueProvider(image -> container);

        provider.acquire();
        provider.close();
        provider.close();

        assertThat(container.stops).isZero();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-17
    @Test
    @DisplayName(
            "after close() the provider may acquire() again and is served the same container, started once")
    void aClosedProviderMayAcquireAgain() {
        AtomicInteger starts = new AtomicInteger();
        TestcontainersDatabaseProvider provider =
                uniqueProvider(image -> {
                    starts.incrementAndGet();
                    return new StubContainer();
                });

        ConnectionSettings first = provider.acquire();
        provider.close();
        ConnectionSettings second = provider.acquire();

        assertThat(second).isEqualTo(first);
        assertThat(starts).hasValue(1);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-18
    @Test
    @DisplayName("a second acquire() is refused rather than leaking the first container")
    void aSecondAcquireIsRefused() {
        try (StubContainer container = new StubContainer();
                TestcontainersDatabaseProvider provider = uniqueProvider(image -> container)) {

            provider.acquire();

            assertThatThrownBy(provider::acquire)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageContaining("already started a container");
            assertThat(container.stops).isZero();
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-17
    @Test
    @DisplayName(
            "close() cannot fail on a container that refuses to stop, because it never asks it to")
    void closeNeverAsksTheContainerToStop() {
        // Replaces the former "a failing stop is not retried" test: close() no longer stops
        // anything, so
        // the ordering that test guarded no longer exists. What remains observable is that a
        // container
        // which would refuse to stop is never asked.
        StubContainer container = new StubContainer(true);
        TestcontainersDatabaseProvider provider = uniqueProvider(image -> container);
        provider.acquire();

        provider.close();
        provider.close();

        assertThat(container.stops).isZero();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-17
    @Test
    @DisplayName("close() without an acquire() is a no-op, so the defensive release path is safe")
    void closeWithoutAcquireIsANoOp() {
        StubContainer container = new StubContainer();

        provider(name -> true, image -> container).close();

        assertThat(container.stops).isZero();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-15
    @Test
    @DisplayName(
            "a container that will not start names the image, the usual causes and the way out")
    void aFailedStartNamesBothUsualCauses() {
        IllegalStateException launchFailure =
                new IllegalStateException("Could not find a valid Docker environment");
        String failing = uniqueImage();
        try (TestcontainersDatabaseProvider provider =
                new TestcontainersDatabaseProvider(
                        failing,
                        name -> true,
                        image -> {
                            throw launchFailure;
                        },
                        share)) {

            assertThatThrownBy(provider::acquire)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageContaining(failing)
                    .hasMessageContaining("Docker daemon")
                    .hasMessageContaining("cannot be pulled")
                    .hasMessageContaining("mode(TestDatabaseMode.ENVIRONMENT)")
                    .hasCause(launchFailure);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-20
    @Test
    @DisplayName(
            "acquire() without Testcontainers present is addressed, not a NoClassDefFoundError")
    void acquireWithoutTestcontainersIsAddressed() {
        try (TestcontainersDatabaseProvider provider =
                provider(name -> false, image -> new StubContainer())) {

            assertThatThrownBy(provider::acquire)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageStartingWith(
                            "Testcontainers is not on the classpath: " + provider.remedy())
                    .hasMessageContaining("org.testcontainers:postgresql");
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-19
    @Test
    @DisplayName("the remedy names the dependency, the daemon and the image that would be started")
    void theRemedyNamesTheImage() {
        try (TestcontainersDatabaseProvider provider =
                provider(name -> false, image -> new StubContainer())) {
            assertThat(provider.id()).isEqualTo("testcontainers");
            assertThat(provider.remedy())
                    .contains("org.testcontainers:postgresql")
                    .contains("Docker daemon")
                    .contains(TestcontainersDatabaseProvider.DEFAULT_IMAGE);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-11
    @Test
    @DisplayName("a blank image is refused where it is configured, naming the default")
    // Not wrapped in try-with-resources: the constructor always throws here (the blank check runs
    // before any field is set), so no object is ever returned to close - and a resource variable
    // never referenced in its own try body is itself a compiler warning (-Xlint:try) under this
    // project's -Werror gate. The suppression is deliberately a point suppression at the site.
    @SuppressWarnings("resource") // constructor always throws before returning an object
    void aBlankImageIsRefused() {
        assertThatThrownBy(() -> new TestcontainersDatabaseProvider("  "))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining(TestcontainersDatabaseProvider.DEFAULT_IMAGE);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-11
    // Pins DATABASE-TESTKIT-CONTAINERS-12
    @Test
    @DisplayName(
            "an untagged image is refused at this type's own boundary too, not only at build()")
    // The builder is not the only door: this constructor is public API a consumer composing its own
    // selector reaches directly, so the pin requirement is enforced where the value lands as well
    // as
    // where it is written. One rule (isUnpinnedImage), two sites, each with its own message.
    // Not wrapped in try-with-resources: see aBlankImageIsRefused's own comment - the constructor
    // always throws here too, so there is nothing a resource clause could ever close. The
    // suppression is deliberately
    // a point suppression at the site.
    @SuppressWarnings("resource") // constructor always throws before returning an object
    void anUntaggedImageIsRefusedAtTheTypeBoundary() {
        assertThatThrownBy(() -> new TestcontainersDatabaseProvider("postgres"))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("names no tag and no digest");

        try (TestcontainersDatabaseProvider pinned =
                new TestcontainersDatabaseProvider("pgvector/pgvector:pg17")) {
            assertThat(pinned.remedy())
                    .as("naming a concrete image is still the consumer's own call")
                    .contains("pgvector/pgvector:pg17");
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-11
    // Pins DATABASE-TESTKIT-CONTAINERS-13
    @Test
    @DisplayName("the empty-delimiter forms are refused here too, not only at build()")
    // Verified rather than assumed: both throwing sites route through
    // isUnpinnedImage, so a change to the rule covers both - and this is the assertion that
    // says so, at the door the builder does not guard. The build() side is covered by the builder
    // tests.
    // Not wrapped in try-with-resources: both constructors always throw (see aBlankImageIsRefused's
    // own comment), so neither ever returns an object a resource clause could close. The
    // suppression is deliberately a
    // point suppression at the site.
    @SuppressWarnings("resource") // both constructors always throw before returning an object
    void anEmptyTagOrDigestIsRefusedAtTheTypeBoundary() {
        assertThatThrownBy(() -> new TestcontainersDatabaseProvider("postgres:"))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("names no tag and no digest");
        assertThatThrownBy(() -> new TestcontainersDatabaseProvider("postgres@"))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("names no tag and no digest");
    }

    private static @NotNull String uniqueImage() {
        return "postgres:qa-" + UUID.randomUUID().toString().replace("-", "");
    }

    private @NotNull TestcontainersDatabaseProvider uniqueProvider(
            @NotNull TestcontainersDatabaseProvider.ContainerStarter starter) {
        return new TestcontainersDatabaseProvider(uniqueImage(), name -> true, starter, share);
    }

    private @NotNull TestcontainersDatabaseProvider provider(
            @NotNull TestcontainersDatabaseProvider.ClasspathProbe probe,
            @NotNull TestcontainersDatabaseProvider.ContainerStarter starter) {
        return new TestcontainersDatabaseProvider(
                TestcontainersDatabaseProvider.DEFAULT_IMAGE, probe, starter, share);
    }

    /**
     * A hand-written stub rather than a mock: the whole contract is two methods, and the one fact under
     * test a mock would have to be asked for — how many times it was stopped — is a single counter here.
     */
    private static final class StubContainer
            implements TestcontainersDatabaseProvider.ContainerHandle {

        private final boolean failOnClose;

        private int stops;

        private StubContainer() {
            this(false);
        }

        private StubContainer(boolean failOnClose) {
            this.failOnClose = failOnClose;
        }

        @Override
        public @NotNull ConnectionSettings settings() {
            return STARTED;
        }

        @Override
        public void close() {
            // Counted BEFORE the throw: the point of the failing variant is proving the provider
            // never
            // asks a second time, which a counter incremented only on success could not tell apart
            // from
            // "the stop never happened".
            stops++;
            if (failOnClose) {
                throw new IllegalStateException("container refused to stop");
            }
        }
    }
}

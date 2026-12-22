package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * One container per distinct image per test JVM, with no Docker: a counting fake {@code ContainerStarter}
 * stands in for the start.
 *
 * <p>Each test builds its providers on a private {@link SharedContainers} (a fresh one per test
 * instance), so no test leaves an entry in the JVM-wide share. Unique image tags are kept as a second,
 * harmless guard.
 */
class SharedContainerTest {

    /** A fresh share per test: JUnit makes a new instance of this class for every test method. */
    private final SharedContainers share = new SharedContainers();

    // Pins DATABASE-TESTKIT-CONTAINERS-22
    @Test
    @DisplayName(
            "two providers of one image, acquired one after another, start one container and get the same settings")
    void oneImageStartsOneContainer() {
        String image = uniqueImage();
        CountingStarter starter = new CountingStarter();

        ConnectionSettings first;
        try (TestcontainersDatabaseProvider one = provider(image, starter)) {
            first = one.acquire();
        }
        ConnectionSettings second;
        try (TestcontainersDatabaseProvider two = provider(image, starter)) {
            second = two.acquire();
        }

        assertThat(starter.starts(image)).isEqualTo(1);
        assertThat(second).isEqualTo(first);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-22
    @Test
    @DisplayName("two providers held at the same time share the container of their image too")
    void simultaneouslyHeldProvidersShareTheContainer() {
        String image = uniqueImage();
        CountingStarter starter = new CountingStarter();

        try (TestcontainersDatabaseProvider one = provider(image, starter);
                TestcontainersDatabaseProvider two = provider(image, starter)) {

            assertThat(two.acquire()).isEqualTo(one.acquire());
        }
        assertThat(starter.starts(image)).isEqualTo(1);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-22
    @Test
    @DisplayName("two different images start two containers, each with its own settings")
    void differentImagesStartTwoContainers() {
        String imageOne = uniqueImage();
        String imageTwo = uniqueImage();
        CountingStarter starter = new CountingStarter();

        ConnectionSettings settingsOne;
        ConnectionSettings settingsTwo;
        try (TestcontainersDatabaseProvider one = provider(imageOne, starter);
                TestcontainersDatabaseProvider two = provider(imageTwo, starter)) {
            settingsOne = one.acquire();
            settingsTwo = two.acquire();
        }

        assertThat(starter.starts(imageOne)).isEqualTo(1);
        assertThat(starter.starts(imageTwo)).isEqualTo(1);
        assertThat(settingsTwo).isNotEqualTo(settingsOne);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-17
    // Pins DATABASE-TESTKIT-CONTAINERS-23
    @Test
    @DisplayName(
            "releasing the first provider does not stop the shared container the next one is served")
    void releasingAProviderDoesNotStopTheSharedContainer() {
        String image = uniqueImage();
        CountingStarter starter = new CountingStarter();

        TestcontainersDatabaseProvider first = provider(image, starter);
        first.acquire();
        first.close();
        try (TestcontainersDatabaseProvider second = provider(image, starter)) {
            second.acquire();

            assertThat(starter.stops(image)).isZero();
        }

        assertThat(starter.stops(image)).isZero();
        assertThat(starter.starts(image)).isEqualTo(1);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-25
    @Test
    @DisplayName(
            "after a failed start the next acquisition of that image fails with the first failure as cause, no new start")
    void aFailedStartIsRemembered() {
        String image = uniqueImage();
        IllegalStateException failure = new IllegalStateException("no docker");
        CountingStarter starter = new CountingStarter(failure, null);

        try (TestcontainersDatabaseProvider first = provider(image, starter)) {
            assertThatThrownBy(first::acquire)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasCause(failure);
        }
        try (TestcontainersDatabaseProvider second = provider(image, starter)) {
            assertThatThrownBy(second::acquire)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasCause(failure);
        }

        assertThat(starter.starts(image)).isEqualTo(1);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-25
    @Test
    @DisplayName("a failed start of one image does not stop another image from starting normally")
    void aFailureIsPerImage() {
        String failing = uniqueImage();
        String healthy = uniqueImage();
        CountingStarter starter =
                new CountingStarter(new IllegalStateException("no docker"), failing);

        try (TestcontainersDatabaseProvider bad = provider(failing, starter);
                TestcontainersDatabaseProvider good = provider(healthy, starter)) {
            assertThatThrownBy(bad::acquire).isInstanceOf(KekropTestkitException.class);

            assertThat(good.acquire()).isNotNull();
        }

        assertThat(starter.starts(healthy)).isEqualTo(1);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-27
    @Test
    @DisplayName(
            "fixtures acquiring one image concurrently start one container and all get its settings")
    void concurrentAcquisitionStartsOneContainer() throws Exception {
        String image = uniqueImage();
        int threads = 8;
        CountingStarter starter = new CountingStarter(null, null);
        starter.startMillis = 100;

        List<Throwable> failures = new ArrayList<>();
        List<ConnectionSettings> served = acquireConcurrently(threads, image, starter, failures);

        assertThat(failures).isEmpty();
        assertThat(starter.starts(image)).isEqualTo(1);
        assertThat(served).hasSize(threads).containsOnly(served.getFirst());
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-27
    // Pins DATABASE-TESTKIT-CONTAINERS-25
    @Test
    @DisplayName(
            "when the concurrently awaited start fails, every fixture sees the remembered failure, one start")
    void concurrentAcquisitionSeesTheRememberedFailure() throws Exception {
        String image = uniqueImage();
        int threads = 8;
        IllegalStateException failure = new IllegalStateException("no docker");
        CountingStarter starter = new CountingStarter(failure, null);
        starter.startMillis = 100;

        List<Throwable> failures = new ArrayList<>();
        List<ConnectionSettings> served = acquireConcurrently(threads, image, starter, failures);

        assertThat(served).isEmpty();
        assertThat(failures)
                .hasSize(threads)
                .allSatisfy(thrown ->
                        assertThat(thrown)
                                .isInstanceOf(KekropTestkitException.class)
                                .hasCause(failure));
        assertThat(starter.starts(image)).isEqualTo(1);
    }

    private @NotNull List<ConnectionSettings> acquireConcurrently(
            int threads,
            @NotNull String image,
            @NotNull CountingStarter starter,
            @NotNull List<Throwable> failures)
            throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            // close() alone would wait for tasks still parked on the latch if an assertion below
            // throws.
            try {
                CountDownLatch ready = new CountDownLatch(threads);
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Object>> futures = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    futures.add(
                            pool.submit(() -> {
                                try (TestcontainersDatabaseProvider provider =
                                        provider(image, starter)) {
                                    ready.countDown();
                                    go.await();
                                    return provider.acquire();
                                } catch (KekropTestkitException refused) {
                                    return refused;
                                }
                            }));
                }
                ready.await();
                go.countDown();
                List<ConnectionSettings> served = new ArrayList<>();
                for (Future<Object> future : futures) {
                    Object outcome = future.get(10, TimeUnit.SECONDS);
                    if (outcome instanceof ConnectionSettings settings) {
                        served.add(settings);
                    } else {
                        failures.add((Throwable) outcome);
                    }
                }
                return served;
            } finally {
                pool.shutdownNow();
            }
        }
    }

    private static @NotNull String uniqueImage() {
        return "postgres:qa-" + UUID.randomUUID().toString().replace("-", "");
    }

    private @NotNull TestcontainersDatabaseProvider provider(
            @NotNull String image,
            @NotNull TestcontainersDatabaseProvider.ContainerStarter starter) {
        return new TestcontainersDatabaseProvider(image, name -> true, starter, share);
    }

    /** Counts starts and stops per image; every started container reports settings of its own port. */
    private static final class CountingStarter
            implements TestcontainersDatabaseProvider.ContainerStarter {

        private final Map<String, AtomicInteger> starts = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> stops = new ConcurrentHashMap<>();
        private final AtomicInteger ports = new AtomicInteger(30000);
        private final @Nullable RuntimeException failure;
        private final @Nullable String failingImage;

        private volatile long startMillis;

        private CountingStarter() {
            this(null, null);
        }

        private CountingStarter(@Nullable RuntimeException failure, @Nullable String failingImage) {
            this.failure = failure;
            this.failingImage = failingImage;
        }

        @Override
        public @NotNull TestcontainersDatabaseProvider.ContainerHandle start(
                @NotNull String image) {
            starts.computeIfAbsent(image, key -> new AtomicInteger()).incrementAndGet();
            if (startMillis > 0) {
                try {
                    Thread.sleep(startMillis);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
            }
            if (failure != null && (failingImage == null || failingImage.equals(image))) {
                throw failure;
            }
            ConnectionSettings settings =
                    new ConnectionSettings(
                            "jdbc:postgresql://localhost:" + ports.incrementAndGet() + "/test",
                            "test",
                            "test");
            return new TestcontainersDatabaseProvider.ContainerHandle() {
                @Override
                public @NotNull ConnectionSettings settings() {
                    return settings;
                }

                @Override
                public void close() {
                    stops.computeIfAbsent(image, key -> new AtomicInteger()).incrementAndGet();
                }
            };
        }

        private int starts(@NotNull String image) {
            AtomicInteger count = starts.get(image);
            return count == null ? 0 : count.get();
        }

        private int stops(@NotNull String image) {
            AtomicInteger count = stops.get(image);
            return count == null ? 0 : count.get();
        }
    }
}

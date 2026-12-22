package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The stop-all operation the JVM shutdown hook runs, on a private share and with counting fakes, so it
 * needs no Docker and no JVM exit.
 */
class SharedContainersStopAllTest {

    /** Counts its stops; throws from the stop when told to. */
    private static final class FakeContainer
            implements TestcontainersDatabaseProvider.ContainerHandle {

        private final boolean failOnStop;
        private int stops;

        private FakeContainer(boolean failOnStop) {
            this.failOnStop = failOnStop;
        }

        @Override
        public @NotNull ConnectionSettings settings() {
            return new ConnectionSettings("jdbc:postgresql://localhost:1/test", "test", "test");
        }

        @Override
        public void close() {
            stops++;
            if (failOnStop) {
                throw new IllegalStateException("container refused to stop");
            }
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-23
    @Test
    @DisplayName("stopAll stops every started container once, and a second call stops nothing")
    void stopsEveryStartedContainerOnceAndIsIdempotent() {
        SharedContainers share = new SharedContainers();
        List<FakeContainer> containers = new ArrayList<>();
        for (String image : List.of("postgres:a", "postgres:b", "postgres:c")) {
            share.acquire(
                    image,
                    name -> {
                        FakeContainer container = new FakeContainer(false);
                        containers.add(container);
                        return container;
                    });
        }

        share.stopAll();
        share.stopAll();

        assertThat(containers)
                .hasSize(3)
                .allSatisfy(container -> assertThat(container.stops).isEqualTo(1));
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-23
    @Test
    @DisplayName("a container whose stop throws does not keep the others from being stopped")
    void aThrowingStopDoesNotPreventTheOthers() {
        SharedContainers share = new SharedContainers();
        // The share owns the containers; they are created inside the starters, as in the test
        // above.
        Map<String, FakeContainer> started = new HashMap<>();
        for (String image : List.of("postgres:first", "postgres:refusing", "postgres:last")) {
            share.acquire(
                    image,
                    name -> {
                        FakeContainer container =
                                new FakeContainer(name.equals("postgres:refusing"));
                        started.put(name, container);
                        return container;
                    });
        }
        FakeContainer first = started.get("postgres:first");
        FakeContainer refusing = started.get("postgres:refusing");
        FakeContainer last = started.get("postgres:last");

        assertThatThrownBy(share::stopAll)
                .isInstanceOf(KekropTestkitException.class)
                .hasCauseInstanceOf(IllegalStateException.class);

        assertThat(first.stops).isEqualTo(1);
        assertThat(refusing.stops).isEqualTo(1);
        assertThat(last.stops).isEqualTo(1);
        share.stopAll();
        assertThat(refusing.stops).isEqualTo(1);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-23
    @Test
    @DisplayName("stopAll skips an image whose start failed: there is nothing to stop")
    void aRememberedFailureHasNothingToStop() {
        SharedContainers share = new SharedContainers();
        assertThatThrownBy(() ->
                        share.acquire(
                                "postgres:down",
                                name -> {
                                    throw new IllegalStateException("no docker");
                                }))
                .isInstanceOf(IllegalStateException.class);

        share.stopAll();
    }
}

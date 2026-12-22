package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

/**
 * Oracle for the two-pass shutdown: {@link KekropModule#stopping()} on every module before any
 * {@link KekropModule#shutdown()}, on the handle and in the rollback after a failed {@code started()}.
 */
class KekropLifecycleStoppingTest {

    /** Records {@code init/started/stopping/shutdown} into a shared timeline; each hook can be made to throw. */
    private static final class Module implements KekropModule {
        @NotNull private final String id;
        @NotNull private final List<String> timeline;
        private final boolean failInit;
        private final boolean failStarted;
        private final boolean failStopping;
        private final boolean failShutdown;

        Module(
                @NotNull String id,
                @NotNull List<String> timeline,
                boolean failInit,
                boolean failStarted,
                boolean failStopping,
                boolean failShutdown) {
            this.id = id;
            this.timeline = timeline;
            this.failInit = failInit;
            this.failStarted = failStarted;
            this.failStopping = failStopping;
            this.failShutdown = failShutdown;
        }

        Module(@NotNull String id, @NotNull List<String> timeline) {
            this(id, timeline, false, false, false, false);
        }

        @NotNull
        @Override
        public String id() {
            return id;
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            timeline.add(id + ":init");
            if (failInit) {
                throw new IllegalStateException(id + " init failed");
            }
        }

        @Override
        public void started() {
            timeline.add(id + ":started");
            if (failStarted) {
                throw new IllegalStateException(id + " started failed");
            }
        }

        @Override
        public void stopping() {
            timeline.add(id + ":stopping");
            if (failStopping) {
                throw new IllegalStateException(id + " stopping failed");
            }
        }

        @Override
        public void shutdown() {
            timeline.add(id + ":shutdown");
            if (failShutdown) {
                throw new IllegalStateException(id + " shutdown failed");
            }
        }
    }

    @NotNull
    private static KekropLifecycleHandle start(@NotNull KekropModule... modules) {
        return KekropLifecycle.initializeInOrder(
                List.of(modules), KekropModuleRegistry.builder().build());
    }

    @Test
    // Pins LIFECYCLE-STARTUP-22.
    void everyStoppingRunsBeforeTheFirstShutdownAndBothPassesRunInReverseStartupOrder() {
        List<String> timeline = new ArrayList<>();
        KekropLifecycleHandle handle =
                start(
                        new Module("a", timeline),
                        new Module("b", timeline),
                        new Module("c", timeline));
        timeline.clear();

        handle.shutdown();

        assertThat(timeline)
                .containsExactly(
                        "c:stopping",
                        "b:stopping",
                        "a:stopping",
                        "c:shutdown",
                        "b:shutdown",
                        "a:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-22, LIFECYCLE-STARTUP-18.
    void theHandleLogsEachModuleBeforeItsStoppingAndBeforeItsShutdown() {
        CapturingLog log = new CapturingLog();
        KekropLifecycleHandle handle =
                start(new Module("a", new ArrayList<>()), new Module("b", new ArrayList<>()));

        handle.shutdown();

        assertThat(log.infos)
                .containsSequence(
                        "Stopping module 'b'.", "Stopping module 'a'.",
                        "Shutting down module 'b'.", "Shutting down module 'a'.");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-23.
    void aThrowingStoppingIsLoggedNamingTheModuleAndNeitherEndsTheStopPassNorPreventsShutdown() {
        List<String> timeline = new ArrayList<>();
        CapturingLog log = new CapturingLog();
        KekropLifecycleHandle handle =
                start(
                        new Module("a", timeline),
                        new Module("b", timeline, false, false, true, false),
                        new Module("c", timeline));
        timeline.clear();

        assertThatCode(handle::shutdown).doesNotThrowAnyException();

        assertThat(timeline)
                .containsExactly(
                        "c:stopping",
                        "b:stopping",
                        "a:stopping",
                        "c:shutdown",
                        "b:shutdown",
                        "a:shutdown");
        assertThat(log.warns)
                .singleElement()
                .satisfies(line -> assertThat(line).contains("'b'").contains("b stopping failed"));
    }

    @Test
    // Pins LIFECYCLE-STARTUP-23.
    void anErrorFromStoppingPropagates() {
        Error error = new Error("boom");
        KekropLifecycleHandle handle =
                start(
                        new KekropModule() {
                            @NotNull
                            @Override
                            public String id() {
                                return "e";
                            }

                            @Override
                            public void init(@NotNull KekropModuleRegistry registry) {
                                // Nothing to initialize: only stopping() matters here.
                            }

                            @Override
                            public void stopping() {
                                throw error;
                            }
                        });

        assertThatThrownBy(handle::shutdown).isSameAs(error);
    }

    @Test
    // Pins LIFECYCLE-STARTUP-13, LIFECYCLE-STARTUP-23.
    void theShutdownPassStaysFailFastAfterAStopPassThatFailed() {
        List<String> timeline = new ArrayList<>();
        KekropLifecycleHandle handle =
                start(
                        new Module("a", timeline),
                        new Module("b", timeline, false, false, true, true));
        timeline.clear();

        assertThatThrownBy(handle::shutdown)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("b shutdown failed");

        assertThat(timeline).containsExactly("b:stopping", "a:stopping", "b:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-24, LIFECYCLE-STARTUP-9.
    void rollbackAfterAFailedStartedStopsEveryModuleBeforeShuttingAnyDownInReverseOrder() {
        List<String> timeline = new ArrayList<>();
        CapturingLog log = new CapturingLog();

        assertThatThrownBy(() ->
                        start(
                                new Module("a", timeline),
                                new Module("b", timeline, false, true, false, false),
                                new Module("c", timeline)))
                .isInstanceOf(KekropLifecycleException.class);

        assertThat(timeline)
                .containsExactly(
                        "a:init",
                        "b:init",
                        "c:init",
                        "a:started",
                        "b:started",
                        "c:stopping",
                        "b:stopping",
                        "a:stopping",
                        "c:shutdown",
                        "b:shutdown",
                        "a:shutdown");
        // Pins LIFECYCLE-STARTUP-18: the rollback stop pass writes no "Stopping module" line.
        assertThat(log.infos).noneMatch(line -> line.startsWith("Stopping module"));
        assertThat(log.infos)
                .containsSequence(
                        "Rolled back module 'c'.",
                        "Rolled back module 'b'.",
                        "Rolled back module 'a'.");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-21.
    void aSecondShutdownRunsBothPassesAgainInTheSameOrder() {
        List<String> timeline = new ArrayList<>();
        KekropLifecycleHandle handle = start(new Module("a", timeline), new Module("b", timeline));
        timeline.clear();

        handle.shutdown();
        handle.shutdown();

        assertThat(timeline)
                .containsExactly(
                        "b:stopping",
                        "a:stopping",
                        "b:shutdown",
                        "a:shutdown",
                        "b:stopping",
                        "a:stopping",
                        "b:shutdown",
                        "a:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-21, LIFECYCLE-STARTUP-23.
    void aSecondShutdownBehavesTheSameOnFailure() {
        List<String> timeline = new ArrayList<>();
        KekropLifecycleHandle handle =
                start(
                        new Module("a", timeline),
                        new Module("b", timeline, false, false, true, true));
        timeline.clear();

        assertThatThrownBy(handle::shutdown).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(handle::shutdown).isInstanceOf(IllegalStateException.class);

        assertThat(timeline)
                .containsExactly(
                        "b:stopping",
                        "a:stopping",
                        "b:shutdown",
                        "b:stopping",
                        "a:stopping",
                        "b:shutdown");
    }

    @Test
    // Pins LIFECYCLE-STARTUP-24.
    void aFailingStoppingOrShutdownInRollbackIsSuppressedLoggedAndTheRollbackContinues() {
        List<String> timeline = new ArrayList<>();
        CapturingLog log = new CapturingLog();

        KekropLifecycleException thrown;
        try {
            start(
                    new Module("a", timeline, false, false, false, true),
                    new Module("b", timeline, false, true, true, false));
            throw new AssertionError("expected a KekropLifecycleException");
        } catch (KekropLifecycleException e) {
            thrown = e;
        }

        assertThat(thrown.getCause()).hasMessageContaining("b started failed");
        assertThat(thrown.getSuppressed()).hasSize(2);
        assertThat(thrown.getSuppressed()[0]).hasMessageContaining("b stopping failed");
        assertThat(thrown.getSuppressed()[1]).hasMessageContaining("a shutdown failed");
        assertThat(timeline)
                .containsExactly(
                        "a:init",
                        "b:init",
                        "a:started",
                        "b:started",
                        "b:stopping",
                        "a:stopping",
                        "b:shutdown",
                        "a:shutdown");
        assertThat(log.warns)
                .anySatisfy(line -> assertThat(line).contains("'b'").contains("b stopping failed"));
    }

    @Test
    // Pins LIFECYCLE-STARTUP-25, LIFECYCLE-STARTUP-8.
    void rollbackAfterAFailedInitCallsNoStopping() {
        List<String> timeline = new ArrayList<>();

        assertThatThrownBy(() ->
                        start(
                                new Module("a", timeline),
                                new Module("b", timeline, true, false, false, false),
                                new Module("c", timeline)))
                .isInstanceOf(KekropLifecycleException.class);

        assertThat(timeline).containsExactly("a:init", "b:init", "a:shutdown");
    }

    @Test
    // Pins LIFECYCLE-MODULE-3, LIFECYCLE-STARTUP-22.
    void aModuleOverridingNeitherStoppingNorShutdownShutsDownUnchanged() {
        KekropLifecycleHandle handle =
                start(
                        new KekropModule() {
                            @NotNull
                            @Override
                            public String id() {
                                return "minimal";
                            }

                            @Override
                            public void init(@NotNull KekropModuleRegistry registry) {
                                // Nothing to initialize: this module overrides no later hook.
                            }
                        });

        assertThatCode(handle::shutdown).doesNotThrowAnyException();
    }
}

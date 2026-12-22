package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

/**
 * Oracle for {@link KekropRunningModules}: the read-only, live view of every
 * module the lifecycle holds, reachable through {@link KekropModuleRegistry} — a module reads
 * {@code registry.get(KekropRunningModules.class, id())} the same way it reads any other entry.
 * <p>
 * Constructed directly here (package-private constructor) rather than through a full
 * {@link KekropLifecycle#initializeInOrder} run — {@code KekropLifecycleTest} already pins that this
 * view is actually reachable from the registry during {@code init()}; this class is the dedicated oracle
 * for the view's own shape and behavior.
 */
class KekropRunningModulesTest {

    /**
     * A module whose {@link KekropModule#ready()} is toggled directly by the test, standing in for
     * whatever internal condition a real module would flip.
     */
    private static final class ReadinessModule implements KekropModule {
        @NotNull private final String id;
        private volatile boolean ready;

        ReadinessModule(@NotNull String id, boolean ready) {
            this.id = id;
            this.ready = ready;
        }

        @NotNull
        @Override
        public String id() {
            return id;
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            // Nothing to do: readiness is toggled directly by the test.
        }

        @Override
        public boolean ready() {
            return ready;
        }

        void setReady(boolean ready) {
            this.ready = ready;
        }
    }

    @Test
    // Pins LIFECYCLE-RUNNING-2.
    void entriesListEveryModuleInOrderExposingOnlyIdAndReady() {
        ReadinessModule alpha = new ReadinessModule("alpha", true);
        ReadinessModule bravo = new ReadinessModule("bravo", false);

        KekropRunningModules view = new KekropRunningModules(List.of(alpha, bravo));

        assertThat(view.entries()).hasSize(2);
        assertThat(view.entries().get(0).id()).isEqualTo("alpha");
        assertThat(view.entries().get(0).ready()).isTrue();
        assertThat(view.entries().get(1).id()).isEqualTo("bravo");
        assertThat(view.entries().get(1).ready()).isFalse();
    }

    @Test
    // Pins LIFECYCLE-RUNNING-3.
    void readyIsReadLiveNotSnapshottedAtConstruction() {
        ReadinessModule alpha = new ReadinessModule("alpha", false);
        KekropRunningModules view = new KekropRunningModules(List.of(alpha));
        KekropRunningModules.Entry entry = view.entries().getFirst();

        assertThat(entry.ready()).isFalse();

        alpha.setReady(true);

        assertThat(entry.ready()).isTrue();
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // the point of this test IS that mutating the unmodifiable view
    // throws — not an accidental modification
    // Pins LIFECYCLE-RUNNING-4.
    void entriesListIsUnmodifiable() {
        KekropRunningModules view =
                new KekropRunningModules(List.of(new ReadinessModule("alpha", true)));

        assertThatThrownBy(() -> view.entries().add(null))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    // Pins LIFECYCLE-RUNNING-4.
    void emptyModuleListProducesAnEmptyView() {
        KekropRunningModules view = new KekropRunningModules(List.of());

        assertThat(view.entries()).isEmpty();
    }

    @Test
    // Pins LIFECYCLE-RUNNING-5.
    void entryExposesNoModuleAccessOnlyIdAndReady() {
        // Pins the requirement that an entry must never allow calling
        // init/started/shutdown on another module — the only public methods Entry declares are id()
        // and ready(), no path back to the wrapped KekropModule at all.
        Method[] methods = KekropRunningModules.Entry.class.getDeclaredMethods();

        List<String> publicMethodNames =
                Arrays.stream(methods)
                        .filter(m -> Modifier.isPublic(m.getModifiers()))
                        .map(Method::getName)
                        .toList();

        assertThat(publicMethodNames).containsExactlyInAnyOrder("id", "ready");
    }
}

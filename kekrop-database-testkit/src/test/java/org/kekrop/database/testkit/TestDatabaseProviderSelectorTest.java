package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The mode-selection rule and, above all, the fail-fast: no provider available
 * must produce a message that names every remedy, never a skip.
 */
class TestDatabaseProviderSelectorTest {

    // Pins DATABASE-TESTKIT-MODES-2
    @Test
    @DisplayName("the first available candidate wins, in the order given")
    void firstAvailableWins() {
        StubProvider first = new StubProvider("first", true);
        StubProvider second = new StubProvider("second", true);

        assertThat(new TestDatabaseProviderSelector(List.of(first, second)).select())
                .isSameAs(first);
    }

    // Pins DATABASE-TESTKIT-MODES-2
    @Test
    @DisplayName("an unavailable candidate is passed over, not acquired")
    void unavailableCandidateIsPassedOver() {
        StubProvider unavailable = new StubProvider("unavailable", false);
        StubProvider available = new StubProvider("available", true);

        assertThat(new TestDatabaseProviderSelector(List.of(unavailable, available)).select())
                .isSameAs(available);
        assertThat(unavailable.acquired).isFalse();
    }

    // Pins DATABASE-TESTKIT-MODES-2
    @Test
    @DisplayName("select() never acquires: acquisition is the caller's own, single step")
    void selectDoesNotAcquire() {
        StubProvider available = new StubProvider("available", true);

        try (TestDatabaseProvider selected =
                new TestDatabaseProviderSelector(List.of(available)).select()) {
            assertThat(selected).isSameAs(available);
            assertThat(available.acquired).isFalse();
        }
    }

    // Pins DATABASE-TESTKIT-MODES-3
    @Test
    @DisplayName(
            "nothing available: the failure lists every candidate's remedy and refuses to skip")
    void noProviderAvailableNamesEveryRemedy() {
        TestDatabaseProviderSelector selector =
                new TestDatabaseProviderSelector(
                        List.of(
                                new StubProvider("environment", false),
                                new StubProvider("testcontainers", false)));

        assertThatThrownBy(selector::select)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("environment: remedy for environment")
                .hasMessageContaining("testcontainers: remedy for testcontainers")
                .hasMessageContaining("tried in the order listed")
                .hasMessageContaining("never skips a test");
    }

    // Pins DATABASE-TESTKIT-MODES-4
    @Test
    @DisplayName("a selector with no candidates fails where it is built, naming the real mistake")
    void emptyCandidateListIsRejected() {
        assertThatThrownBy(() -> new TestDatabaseProviderSelector(List.of()))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("at least one candidate provider");
    }

    // Pins DATABASE-TESTKIT-MODES-2
    @Test
    @DisplayName(
            "the selector holds a defensive copy: changing the caller's list afterwards changes nothing")
    void selectorHoldsADefensiveCopyOfTheCandidateList() {
        StubProvider unavailable = new StubProvider("unavailable", false);
        StubProvider available = new StubProvider("available", true);
        List<TestDatabaseProvider> candidates = new ArrayList<>(List.of(unavailable));
        TestDatabaseProviderSelector selector = new TestDatabaseProviderSelector(candidates);

        candidates.add(available);

        assertThatThrownBy(selector::select).isInstanceOf(KekropTestkitException.class);
    }

    // Pins DATABASE-TESTKIT-MODES-3
    @Test
    @DisplayName(
            "the failure message has the documented shape: opening, one line per candidate, note, closing")
    void noProviderAvailableMessageHasTheDocumentedShape() {
        TestDatabaseProviderSelector selector =
                new TestDatabaseProviderSelector(
                        List.of(new StubProvider("only", false)), "a note about the pinned mode");

        assertThatThrownBy(selector::select)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageStartingWith("No test database is available")
                .hasMessageContaining("\n  - only: remedy for only")
                .as("a single candidate has no order to announce")
                .hasMessageNotContaining("tried in the order listed")
                .hasMessageContaining("\na note about the pinned mode")
                .hasMessageEndingWith(
                        "never substitutes an in-memory database: "
                                + "a suite that silently tested nothing is a false negative.");
    }

    // Pins DATABASE-TESTKIT-MODES-3
    @Test
    @DisplayName(
            "without a selection note the message carries none, and the closing statement still ends it")
    void noProviderAvailableMessageWithoutANoteAddsNothing() {
        TestDatabaseProviderSelector selector =
                new TestDatabaseProviderSelector(List.of(new StubProvider("only", false)));

        assertThatThrownBy(selector::select)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("only: remedy for only\nThe testkit never skips a test");
    }

    // Pins DATABASE-TESTKIT-MODES-4
    @Test
    @DisplayName(
            "the constructor with a selection note applies the empty-list check too; a null list is an NPE")
    @SuppressWarnings(
            "DataFlowIssue") // the null is the point: a null list must be refused, not tolerated
    void bothConstructorsRefuseNothingToSelectFrom() {
        assertThatThrownBy(() -> new TestDatabaseProviderSelector(List.of(), "a note"))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("at least one candidate provider");
        assertThatThrownBy(() -> new TestDatabaseProviderSelector(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new TestDatabaseProviderSelector(null, "a note"))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * A hand-written stub rather than a mock: {@link TestDatabaseProvider} is a plain contract with no
     * infrastructure behind it, and the one fact under test that a mock would have to be asked for —
     * whether {@code acquire()} was called — is a single boolean field here.
     */
    private static final class StubProvider implements TestDatabaseProvider {

        private final String id;
        private final boolean available;
        private boolean acquired;

        private StubProvider(String id, boolean available) {
            this.id = id;
            this.available = available;
        }

        @Override
        public @NotNull String id() {
            return id;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public @NotNull String remedy() {
            return "remedy for " + id;
        }

        @Override
        public @NotNull ConnectionSettings acquire() {
            acquired = true;
            return new ConnectionSettings("jdbc:stub:" + id, null, null);
        }

        @Override
        public void close() {
            // Nothing to release.
        }
    }
}

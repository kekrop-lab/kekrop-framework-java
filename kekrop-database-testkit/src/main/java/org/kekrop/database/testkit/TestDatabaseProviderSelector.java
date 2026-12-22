package org.kekrop.database.testkit;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Picks the provider that will serve this run: the <b>first available</b> candidate, in the order the
 * candidates were given.
 *
 * <p><b>Order is the caller's, and it is significant.</b> The automatic rule fixes it: an explicitly
 * named database wins, because naming one is a deliberate act — it is the CI path and the shared-stand
 * path — and only when no database was named does a self-starting mode get a turn. {@link
 * KekropDatabaseExtension} is what assembles the list in that order; this class only walks it. That is
 * what let the Testcontainers mode arrive as one new {@link TestDatabaseProvider} plus one entry in that
 * list, with nothing here rewritten — and it is also why a caller that pins the mode ({@link
 * TestDatabaseMode}) simply hands over a shorter list rather than teaching this class a second rule.
 *
 * <p>No provider available: {@code DATABASE-TESTKIT-MODES-3}, {@code DATABASE-TESTKIT-MODES-10}. The
 * thrown message lists every candidate's own remedy, so a reader is told what to do rather than merely
 * what failed.
 */
public final class TestDatabaseProviderSelector {

    private final @NotNull List<TestDatabaseProvider> candidates;
    private final @Nullable String selectionNote;

    /**
     * @param candidates the providers to try, in priority order; never empty
     * @throws KekropTestkitException if {@code candidates} is empty — a selector with nothing to select
     *                                from could only ever fail, and failing at construction names the
     *                                real mistake instead of reporting it later as "no database
     *                                available"
     */
    public TestDatabaseProviderSelector(@NotNull List<? extends TestDatabaseProvider> candidates) {
        this(candidates, null);
    }

    /**
     * The same selector, plus one line explaining <b>why this candidate list is the list it is</b> —
     * printed as part of the failure when nothing can serve. It exists for a caller that pinned the mode
     * ({@link TestDatabaseMode}) and so handed over a <i>shortened</i> list
     * ({@code DATABASE-TESTKIT-MODES-9}).
     *
     * @param candidates    the providers to try, in priority order; never empty
     * @param selectionNote one line about how this list was chosen, or {@code null} when the list is
     *                      simply every mode there is
     * @throws KekropTestkitException if {@code candidates} is empty
     */
    public TestDatabaseProviderSelector(
            @NotNull List<? extends TestDatabaseProvider> candidates,
            @Nullable String selectionNote) {
        Objects.requireNonNull(candidates, "candidates");
        if (candidates.isEmpty()) {
            throw new KekropTestkitException(
                    "TestDatabaseProviderSelector needs at least one candidate provider; it was given none.");
        }
        this.candidates = List.copyOf(candidates);
        this.selectionNote = selectionNote;
    }

    /**
     * Returns the first candidate whose {@link TestDatabaseProvider#isAvailable()} answers {@code true}.
     * The selected provider is <b>not</b> acquired here: {@code DATABASE-TESTKIT-MODES-2}.
     *
     * @return the selected provider
     * @throws KekropTestkitException if no candidate is available, listing every candidate's remedy
     */
    public @NotNull TestDatabaseProvider select() {
        for (TestDatabaseProvider candidate : candidates) {
            if (candidate.isAvailable()) {
                return candidate;
            }
        }
        throw new KekropTestkitException(noProviderAvailableMessage());
    }

    private @NotNull String noProviderAvailableMessage() {
        StringBuilder message =
                new StringBuilder(
                        "No test database is available: none of the testkit's modes can serve one here. "
                                + "Pick whichever of these fits this run");
        if (candidates.size() > 1) {
            message.append(" (they are tried in the order listed)");
        }
        message.append(':');
        for (TestDatabaseProvider candidate : candidates) {
            message.append("\n  - ").append(candidate.id()).append(": ").append(candidate.remedy());
        }
        if (selectionNote != null) {
            message.append('\n').append(selectionNote);
        }
        message.append(
                "\nThe testkit never skips a test and never substitutes an in-memory database: "
                        + "a suite that silently tested nothing is a false negative.");
        return message.toString();
    }
}

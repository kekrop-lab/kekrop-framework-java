package org.kekrop.database.core.changelog;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One sealed release file's worth of change-log entries, plus its own place in the release DAG
 * ({@code DATABASE-CORE-RUNNER-2}: the release history is a DAG, like git; each release file declares
 * its parent releases in {@code after}).
 *
 * <p>{@link ChangeLogRunner} treats {@code id} purely as an opaque DAG-node identifier and {@code after}
 * as that node's parent pointers — it never parses a version string, compares versions numerically, or
 * assumes a linear history. Building instances of this record from the sealed {@code v<version>.yaml}
 * files themselves (the file-level schema: {@code after}, {@code entries}, the embedded snapshot, the
 * checksum) is {@code kekrop-database-handler}'s concern (facts {@code DATABASE-HANDLER-YAML-3},
 * {@code DATABASE-HANDLER-YAML-10}), not this record's.
 *
 * @param id       this release's id — its version string, taken from the {@code v<version>.yaml} file
 *                 name; one DAG node. Never equal to any {@link ChangeLogEntry#id} in the same change log
 *                 (the two share one id-space in the history table, see {@link ChangeLogRunner}).
 * @param after    the parent release id(s) this release was sealed on top of — empty for a release with
 *                 no parent (the very first one on a line); more than one entry after a hotfix branch
 *                 merge
 * @param entries  this release's own entries, applied in list order when the release is missing from the
 *                 database
 * @param checksum this release's content checksum, which freezes a sealed release file — compared
 *                 against the history table's recorded value for this release's {@link #id} on every
 *                 later {@code open(...)}, catching a sealed file edited after it was applied
 */
public record ChangeLogRelease(
        @NotNull String id,
        @NotNull List<@NotNull String> after,
        @NotNull List<@NotNull ChangeLogEntry> entries,
        @NotNull String checksum) {

    /**
     * Validates the components and takes unmodifiable defensive copies of the lists.
     *
     * @throws NullPointerException if a component, or an element of a list component, is {@code null}
     */
    public ChangeLogRelease {
        Objects.requireNonNull(id, "id");
        after = List.copyOf(Objects.requireNonNull(after, "after"));
        entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        Objects.requireNonNull(checksum, "checksum");
    }
}

package org.kekrop.database.core.changelog;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The neutral change-log model for ONE database (one change log per database, not per Maven module):
 * every release the artifact's history could reach (not merely its direct ancestry, see {@link
 * ChangeLogRunner#apply}), the release head(s) to walk {@code after} backward from, and
 * {@code current.yaml}'s pending (unsealed) entries.
 *
 * <p>Built and registered by a {@link ChangeLogRegistrar} discovered via {@link
 * java.util.ServiceLoader}. Reading, validating and baking the {@code .yaml} files into one of these is
 * {@code kekrop-database-handler}'s concern (facts {@code DATABASE-HANDLER-YAML-1} to
 * {@code DATABASE-HANDLER-YAML-12}); this record does not care where its data came from, so a
 * hand-built instance is as valid as a baked one.
 *
 * @param databaseName the {@link org.kekrop.database.core.config.KekropDatabaseConfig#name()} this
 *                      change log belongs to — {@link ChangeLogRegistry} is keyed by this value
 * @param heads         the release id(s) this artifact's build declares as the current tip(s) of its
 *                      release history — ordinarily exactly one; empty when the artifact has no sealed
 *                      release yet (only {@code current} applies); {@link ChangeLogRunner#apply} walks
 *                      {@code after} backward from every head to build the full ancestry, so more than
 *                      one head legitimately reaches releases that are not on each other's line
 * @param releases      every release known to this artifact's build, not only the ancestry of {@code
 *                      heads} — {@link ChangeLogRunner#apply} computes the reachable subset itself
 * @param current       {@code current.yaml}'s entries, in file order
 */
public record ChangeLog(
        @NotNull String databaseName,
        @NotNull List<@NotNull String> heads,
        @NotNull List<@NotNull ChangeLogRelease> releases,
        @NotNull List<@NotNull ChangeLogEntry> current) {

    /**
     * Validates the components and takes unmodifiable defensive copies of the lists.
     *
     * @throws NullPointerException if a component, or an element of a list component, is {@code null}
     */
    public ChangeLog {
        Objects.requireNonNull(databaseName, "databaseName");
        heads = List.copyOf(Objects.requireNonNull(heads, "heads"));
        releases = List.copyOf(Objects.requireNonNull(releases, "releases"));
        current = List.copyOf(Objects.requireNonNull(current, "current"));
    }
}

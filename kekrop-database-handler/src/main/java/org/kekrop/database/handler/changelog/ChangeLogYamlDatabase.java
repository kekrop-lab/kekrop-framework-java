package org.kekrop.database.handler.changelog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * One parsed {@code kekrop/schema-changes/<database name>/} directory:
 * every sealed release found there, plus {@code current.yaml}'s own pending entries — the build-time input
 * {@link SchemaChangeLogValidator} checks and {@link SchemaChangeLogCodegen} bakes into one generated
 * {@code ChangeLogRegistrar} per database.
 *
 * @param name     the database name (the directory's own name — expected to match a
 *                 {@code KekropDatabaseConfig#name} at runtime, never itself verified here: this handler
 *                 never sees a runtime config)
 * @param releases every sealed release found under this database's directory, sorted by id ({@link
 *                 SchemaChangeLogParser} — deterministic bake order, never file-walk order)
 * @param current  {@code current.yaml}'s own entries, in file order; empty when the file is absent or
 *                 empty
 */
record ChangeLogYamlDatabase(
        @NotNull String name,
        @NotNull List<@NotNull ChangeLogYamlRelease> releases,
        @NotNull List<@NotNull ChangeLogYamlEntry> current) {

    /**
     * This database's own DAG heads — every release id no other release names in {@code after}
     * — sorted for determinism. Factored out so the three sites that used to
     * compute this identically ({@link SchemaChangeLogValidator}, {@link ForgottenEntryOracle},
     * {@link SchemaChangeLogCodegen}) — plus the sealing action's own {@code after} computation — share
     * ONE implementation rather than four copies that could drift.
     *
     * @return the sorted head release ids, never {@code null}; empty when this database has no release yet
     */
    @NotNull
    List<@NotNull String> heads() {
        Set<String> namedAsParent = new HashSet<>();
        for (ChangeLogYamlRelease release : releases) {
            namedAsParent.addAll(release.after());
        }
        List<String> heads = new ArrayList<>();
        for (ChangeLogYamlRelease release : releases) {
            if (!namedAsParent.contains(release.id())) {
                heads.add(release.id());
            }
        }
        Collections.sort(heads);
        return heads;
    }
}

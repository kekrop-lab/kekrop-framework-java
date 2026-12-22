package org.kekrop.database.handler.changelog;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * One table's own complete schema shape for the snapshot format
 * — the neutral schema description: "tables, columns with type/
 * length/precision/nullability, indexes, FKs". Used both for the release file's own embedded
 * {@code snapshot:} field ({@link ChangeLogYamlRelease#snapshot()}) and for {@code TableHandler}'s
 * current-model accumulation ({@link ForgottenEntryOracle#renderSnapshot}) — the SAME shape on both
 * sides of the diff, so a column carried forward untouched by any change-log entry still carries
 * its FULL shape (never only its name, 's own original, narrower format) and a genuine type/shape
 * mismatch on it is detected exactly like a touched one.
 * <p>
 * {@code indexes}/{@code foreignKeys} are recorded for completeness (this format's own stated scope,
 * and's future embedding) but never feed the destructive-difference diff itself — an index/
 * foreign-key difference is never destructive (create/drop+recreate carries no data), so
 * {@link ForgottenEntryOracle}'s own diff only ever reads {@link #columns}.
 *
 * @param columns     every column this table carries, full shape (never only its name)
 * @param indexes     every index this table carries, recorded for completeness only
 * @param foreignKeys every foreign key this table carries, recorded for completeness only
 */
public record SnapshotTable(
        @NotNull List<@NotNull ColumnShape> columns,
        @NotNull List<SnapshotTable.@NotNull Index> indexes,
        @NotNull List<SnapshotTable.@NotNull ForeignKey> foreignKeys) {

    /**
     * One index definition, mirroring {@code TableHandler.IndexInfo}'s own shape (columns by logical/
     * physical name, uniqueness, an optional {@code where} predicate) — never the runtime
     * {@code IndexMeta} itself (no main-sources dependency on {@code kekrop-database-core}).
     */
    public record Index(
            @NotNull List<@NotNull String> columns, boolean unique, @NotNull String where) {}

    /**
     * One foreign key: the owning column's physical name and the physical name of the table it
     * references — mirroring an {@link ColumnShape}-adjacent attribute's own {@code references}
     * relationship, kept as a SEPARATE record rather than a field on {@link ColumnShape} itself, since
     * the Entry YAML syntax's own {@code column}/{@code to}/{@code affects} shapes never carry a
     * reference field at all: a reference divergence is reconciled at the constraint level alone and
     * never recreates the column, which is exactly why an entry never needs to declare one.
     */
    public record ForeignKey(@NotNull String column, @NotNull String referencedTable) {}
}

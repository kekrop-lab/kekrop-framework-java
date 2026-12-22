package org.kekrop.database.core.schema;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * The neutral, actual-schema counterpart of {@link TableMeta} ({@code
 * DATABASE-CORE-OPERATION-4}): one table as introspected from the live database by {@link
 * org.kekrop.database.core.dialect.Dialect#introspect}, with physical types already reverse-mapped to
 * {@link org.kekrop.database.ColumnType} — vendor quirks stay inside the dialect module.
 *
 * <p><b>{@link #meta} carries user columns only, never id/index/FK truth.</b> Mirroring {@link
 * TableMeta}'s "no implicit id" rule: {@link #idState} is the id column's truth,
 * never a {@link TableMeta#attributes()} entry. {@link AttributeMeta#referenceTable()} on every
 * attribute of {@link #meta} is always {@code null} here — foreign-key truth lives in {@link
 * #foreignKeys} instead, addressed by column. {@link TableMeta#indexes()} of {@link
 * #meta} is always empty — index truth lives in {@link #indexes}, which (unlike {@link
 * TableMeta#indexes()}) carries each index's actual physical name.
 *
 * <p><b>An unmappable column never also appears in {@link #meta}'s attributes.</b>
 * {@link AttributeMeta#type()} is {@code @NotNull}, so a physical column whose actual type
 * has no logical mapping structurally cannot be represented as an {@link AttributeMeta} — a dialect
 * reports it exclusively via {@link #unmappableColumns}, by name, never as a {@link
 * TableMeta#attributes()} entry with some placeholder type. The diff always treats it as a
 * type mismatch (drop + recreate) on the strength of the name alone.
 *
 * <p>Immutable value carrier: a Java 21 record, the metadata-model idiom. Structural sanity only
 * is enforced here (non-null members, defensive unmodifiable list copies) — this descriptor trusts the
 * {@link org.kekrop.database.core.dialect.Dialect} implementation that produced it.
 *
 * @param physicalName      the table's actual physical name (already prefixed) — what it is actually
 *                           called in the database, as opposed to {@code meta.name} (logical)
 * @param meta               the table's introspected shape: {@link TableMeta#name()} is the logical
 *                           (prefix-stripped) name, {@link TableMeta#attributes()} are user columns
 *                           only (never the id, never an {@link #unmappableColumns} entry), {@link
 *                           TableMeta#indexes()} is always empty (see {@link #indexes}) and every
 *                           attribute's {@code referenceTable} is {@code null} (see {@link
 *                           #foreignKeys})
 * @param idState            the introspected shape of the framework-owned surrogate id column
 * @param unmappableColumns  the names of physical columns whose actual type has no {@link
 *                           org.kekrop.database.ColumnType} mapping — treated as a type
 *                           mismatch by the diff (drop + recreate); these names are never
 *                           also present in {@link #meta}'s {@link TableMeta#attributes()}
 * @param indexes            the table's actual indexes, each carrying its physical name
 * @param foreignKeys        the table's actual foreign-key constraints, each carrying its physical name
 */
public record ActualTable(
        @NotNull String physicalName,
        @NotNull TableMeta meta,
        @NotNull IdColumnState idState,
        @NotNull List<@NotNull String> unmappableColumns,
        @NotNull List<@NotNull NamedIndex> indexes,
        @NotNull List<@NotNull NamedForeignKey> foreignKeys) {

    /**
     * Validates the components and takes unmodifiable defensive copies of the lists.
     *
     * @throws NullPointerException if a component, or an element of a list component, is {@code null}
     */
    public ActualTable {
        Objects.requireNonNull(physicalName, "physicalName");
        Objects.requireNonNull(meta, "meta");
        Objects.requireNonNull(idState, "idState");
        Objects.requireNonNull(unmappableColumns, "unmappableColumns");
        Objects.requireNonNull(indexes, "indexes");
        Objects.requireNonNull(foreignKeys, "foreignKeys");
        // List.copyOf() throws NullPointerException on a null element, giving per-element
        // null-safety
        // for free alongside the defensive copy (precedent: TableMeta).
        unmappableColumns = List.copyOf(unmappableColumns);
        indexes = List.copyOf(indexes);
        foreignKeys = List.copyOf(foreignKeys);
    }
}

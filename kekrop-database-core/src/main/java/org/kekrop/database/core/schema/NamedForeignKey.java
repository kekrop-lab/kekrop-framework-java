package org.kekrop.database.core.schema;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.metadata.AttributeMeta;

/**
 * One foreign-key constraint as introspected from the actual schema ({@code
 * DATABASE-CORE-OPERATION-5}), carrying the physical constraint name the desired-side {@link
 * AttributeMeta#referenceTable()} deliberately omits.
 *
 * <p><b>Compared by definition, never by name.</b> {@link SchemaReconciler} matches a
 * {@code NamedForeignKey} against a desired reference by ({@link #column}, {@link
 * #referencedTable}) — {@link #name} is carried only so a stale/changed constraint can be dropped
 * by its actual physical name.
 *
 * <p>Immutable value carrier: a Java 21 record, the metadata-model idiom.
 *
 * @param name            the constraint's actual physical name
 * @param column          the referencing column's logical/physical name (the two coincide — column
 *                        names are never prefixed, only table names are)
 * @param referencedTable the referenced table's logical name (prefix-free, mirroring {@link
 *                        AttributeMeta#referenceTable()})
 */
public record NamedForeignKey(
        @NotNull String name, @NotNull String column, @NotNull String referencedTable) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code name}, {@code column} or {@code referencedTable} is
     *                              {@code null}
     */
    public NamedForeignKey {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(column, "column");
        Objects.requireNonNull(referencedTable, "referencedTable");
    }
}

package org.kekrop.database.core.schema;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.metadata.IndexMeta;

/**
 * One index as introspected from the actual schema ({@code DATABASE-CORE-OPERATION-5}),
 * carrying the physical name the desired-side {@link IndexMeta} deliberately omits.
 *
 * <p><b>Compared by definition, never by name.</b> {@link SchemaReconciler} matches a
 * {@code NamedIndex} against a desired {@link IndexMeta} via {@link IndexMeta}'s own value equality
 * (columns, unique, where) — {@link #name} is carried only so a stale/changed index can be dropped
 * by its actual physical name.
 *
 * <p>Immutable value carrier: a Java 21 record, the metadata-model idiom.
 *
 * @param name       the index's actual physical name
 * @param definition the index's actual definition (columns, unique, where)
 */
public record NamedIndex(@NotNull String name, @NotNull IndexMeta definition) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code name} or {@code definition} is {@code null}
     */
    public NamedIndex {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(definition, "definition");
    }
}

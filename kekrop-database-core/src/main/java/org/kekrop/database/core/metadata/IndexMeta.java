package org.kekrop.database.core.metadata;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;

/**
 * The neutral, runtime-side descriptor of one index ({@code
 * DATABASE-CORE-METADATA-11}) — the resolved twin of {@code @Index}, minus a name.
 *
 * <p><b>No index name here.</b> Mirroring {@code @Index}, this descriptor deliberately carries no
 * name: schema reconciliation compares an index by its definition ({@link #columns}, {@link #unique},
 * {@link #where}, {@link #method}, {@link #operatorClass}, {@link #nullsNotDistinct}), never by name.
 * The physical name is chosen
 * deterministically, dialect-side, and is never part of this neutral descriptor.
 *
 * <p>Immutable value carrier: a record, not built through the kekrop-model
 * builder/{@code seal}/ReadOnly idiom. Only structural sanity is enforced here: {@link #columns} must
 * be non-null, hold no {@code null} element, and be non-empty ({@code DATABASE-CORE-METADATA-11});
 * semantic validation (e.g. that every named column exists on the entity) is the handler's build-time
 * job.
 *
 * @param columns          the logical attribute names, in column order, that make up this index;
 *                         non-empty, held as an unmodifiable defensive copy; duplicate names are not
 *                         rejected and the order is significant for equality
 * @param unique           whether this index enforces uniqueness of {@link #columns} across rows
 * @param where            an opaque, dialect-specific DDL predicate for a partial index; {@code ""}
 *                         means "no predicate — index every row" (the {@code @Index.where} contract)
 * @param method           the index method; {@link IndexMethod#BTREE} in the three-argument constructor
 *                         ({@code DATABASE-CORE-METADATA-13})
 * @param operatorClass    the GIN operator class; {@link GinOperatorClass#JSONB_OPS} in the shorter
 *                         constructors; meaningful only for {@link IndexMethod#GIN}
 * @param nullsNotDistinct whether a unique index treats NULLs as equal; {@code false} in the shorter
 *                         constructors ({@code DATABASE-CORE-METADATA-13})
 */
public record IndexMeta(
        @NotNull List<@NotNull String> columns,
        boolean unique,
        @NotNull String where,
        @NotNull IndexMethod method,
        @NotNull GinOperatorClass operatorClass,
        boolean nullsNotDistinct) {

    /**
     * A plain B-tree index definition: {@link IndexMethod#BTREE} with the default {@link
     * GinOperatorClass#JSONB_OPS} and {@code nullsNotDistinct} {@code false}.
     *
     * @param columns the logical attribute names, in column order
     * @param unique  whether the index enforces uniqueness
     * @param where   the partial-index predicate, or {@code ""}
     */
    public IndexMeta(
            @NotNull List<@NotNull String> columns, boolean unique, @NotNull String where) {
        this(columns, unique, where, IndexMethod.BTREE, GinOperatorClass.JSONB_OPS, false);
    }

    /**
     * A definition with {@code nullsNotDistinct} {@code false}. Whether the method, operator class and
     * flags fit together is not checked here (the handler's build-time rules).
     *
     * @param columns       the logical attribute names, in column order
     * @param unique        whether the index enforces uniqueness
     * @param where         the partial-index predicate, or {@code ""}
     * @param method        the index method
     * @param operatorClass the GIN operator class
     */
    public IndexMeta(
            @NotNull List<@NotNull String> columns,
            boolean unique,
            @NotNull String where,
            @NotNull IndexMethod method,
            @NotNull GinOperatorClass operatorClass) {
        this(columns, unique, where, method, operatorClass, false);
    }

    /**
     * Validates the components and takes the defensive copy of {@code columns}.
     *
     * @throws NullPointerException    if {@code columns}, an element of it, {@code where},
     *                                 {@code method} or {@code operatorClass} is {@code null}
     * @throws KekropDatabaseException if {@code columns} is empty
     */
    public IndexMeta {
        Objects.requireNonNull(columns, "columns");
        Objects.requireNonNull(where, "where");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(operatorClass, "operatorClass");
        // List.copyOf() throws NullPointerException on a null element, giving per-element
        // null-safety
        // for free alongside the defensive copy.
        columns = List.copyOf(columns);
        if (columns.isEmpty()) {
            throw new KekropDatabaseException(
                    "IndexMeta.columns must not be empty: an index without columns is not a valid "
                            + "definition");
        }
    }
}

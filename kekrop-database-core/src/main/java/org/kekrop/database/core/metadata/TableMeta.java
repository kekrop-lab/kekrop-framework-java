package org.kekrop.database.core.metadata;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.SchemaMode;

/**
 * The neutral, runtime-side descriptor of one entity's table ({@code
 * DATABASE-CORE-METADATA-3}) — the resolved twin of {@code @Table}.
 *
 * <p><b>No implicit id here.</b> {@link #attributes} never includes the framework-owned surrogate
 * {@code id} column ("every table has {@code id bigint identity}", the id policy) — that is
 * knowledge owned by this descriptor's consumers (the SQL builder, the diff engine), never a list
 * entry that could be confused with a user attribute.
 *
 * <p><b>Implicit {@code version} IS a list entry, unlike {@code id}.</b> {@link #attributes}
 * holds every user attribute plus one hidden, unannotated, framework-owned {@code version} column
 * (appended last by the handler) — unlike {@code id}, it must flow through schema reconciliation as an
 * ordinary column, so it needs to be a list entry to be seen there. The {@code UPDATE ... AND version =
 * ?} (or {@code AND version IS NULL}) conflict-detection logic lives in {@code CrudExecutor.update};
 * here the column merely exists, is stored and is read back.
 *
 * <p><b>Implicit {@code created_at} / {@code updated_at} are list entries too, the same shape as {@code
 * version}.</b> {@link #attributes} additionally holds up to two more hidden, unannotated,
 * framework-owned columns — {@code created_at} and {@code updated_at} — each present independently, iff
 * the entity's {@code @Table(createdAt = true)}/{@code @Table(updatedAt = true)} flag is set (baked by
 * the handler; this descriptor stays agnostic to how a given instance came to carry them). Exactly
 * like {@code version}, they must flow through schema reconciliation as ordinary columns, so they need to
 * be list entries to be seen there. {@code CrudExecutor}'s write path stamps both at INSERT
 * with one shared {@link java.time.Instant}; at UPDATE, only {@code updated_at} is re-stamped —
 * {@code created_at} is never rewritten there, and simply round-trips through the ordinary
 * per-attribute bind path unchanged. Neither is ever evaluated by the {@code notNull} pre-check
 * ({@code DATABASE-CORE-TIMESTAMPS-5}).
 *
 * <p><b>Logical name only.</b> {@link #name} is the resolved logical table name — snake_case
 * derivation and explicit overrides already applied — WITHOUT the runtime table-name prefix:
 * the prefix is per-installation runtime configuration, applied by core only when SQL/DDL text is
 * built.
 *
 * <p>Immutable value carrier: a Java 21 record, not built through the kekrop-model
 * builder/{@code seal}/ReadOnly idiom. Only structural sanity is enforced here (non-null members,
 * defensive unmodifiable list copies);
 * semantic validation (type/parameter applicability, reference targets, …) is the handler's
 * build-time job — this descriptor trusts its baked input ({@code DATABASE-CORE-METADATA-6}). Equality
 * is by value, independent of the source list implementation, and attribute order is significant
 * ({@code DATABASE-CORE-METADATA-2}).
 *
 * @param name       the logical table name (prefix-free)
 * @param schemaMode this table's schema-reconciliation policy ({@link SchemaMode})
 * @param attributes the table's user attributes plus the implicit framework-owned {@code version}
 *                   column and, when their respective {@code @Table} flags are set, the implicit
 *                   framework-owned {@code created_at}/{@code updated_at} columns, in
 *                   declaration order; never includes the implicit id
 * @param indexes    the table's indexes
 */
public record TableMeta(
        @NotNull String name,
        @NotNull SchemaMode schemaMode,
        @NotNull List<@NotNull AttributeMeta> attributes,
        @NotNull List<@NotNull IndexMeta> indexes) {

    /**
     * Validates the components and takes the unmodifiable defensive copies of both lists (empty lists
     * are legal).
     *
     * @throws NullPointerException if a component, or an element of {@code attributes} or {@code
     *                              indexes}, is {@code null}
     */
    public TableMeta {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(schemaMode, "schemaMode");
        Objects.requireNonNull(attributes, "attributes");
        Objects.requireNonNull(indexes, "indexes");
        // List.copyOf() throws NullPointerException on a null element, giving per-element
        // null-safety for free alongside the defensive copy.
        attributes = List.copyOf(attributes);
        indexes = List.copyOf(indexes);
    }
}

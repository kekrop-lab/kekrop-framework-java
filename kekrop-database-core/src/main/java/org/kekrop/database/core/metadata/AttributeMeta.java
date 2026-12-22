package org.kekrop.database.core.metadata;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;

/**
 * The neutral, runtime-side descriptor of one persisted column ({@code
 * DATABASE-CORE-METADATA-8}) — the resolved twin of {@code @Attribute}.
 *
 * <p>Resolved values: {@code DATABASE-CORE-METADATA-6}.
 *
 * <p>References: {@code DATABASE-CORE-METADATA-7}.
 *
 * <p><b>{@code createdAtColumn}/{@code updatedAtColumn} — explicit framework-owned-timestamp markers</b>
 * ({@code DATABASE-CORE-METADATA-8}). {@code CrudExecutor} keys its stamping and its {@code notNull}
 * pre-check skip on these markers, never on the attribute's name alone: a user's own attribute can
 * legitimately be named {@code created_at}/{@code updated_at} too. The two booleans are mutually
 * exclusive, since one column cannot be both. The handler sets them from the entity's
 * {@code @Table(createdAt = true)}/{@code @Table(updatedAt = true)} flags; a hand-written
 * {@code TableMeta}/{@code AttributeMeta} (as this module's own unit tests use) sets them explicitly.
 *
 * <p><b>{@code externalIdColumn} — the same explicit-marker shape, for the framework-owned {@code
 * external_id} column</b> (why it is needed: {@code DATABASE-CORE-METADATA-8}). Mutually exclusive with
 * {@code createdAtColumn}/{@code updatedAtColumn} too: one column cannot be more than one
 * framework-owned marker at once.
 *
 * <p>Immutable value carrier: a Java 21 record, not built through the kekrop-model
 * builder/{@code seal}/ReadOnly idiom. Only structural sanity is enforced here (non-null {@link
 * #name}/{@link #type}, the {@code createdAtColumn}/{@code updatedAtColumn}/{@code externalIdColumn}
 * mutual exclusivity above); semantic validation (parameter applicability, reference-target
 * existence, …) is the handler's build-time job.
 *
 * @param name         the column name (logical, prefix-free — the runtime table-name prefix is
 *                      applied at SQL/DDL-generation time, never carried here)
 * @param type          the closed logical type ({@link ColumnType})
 * @param length        the resolved {@code length} parameter, or {@code -1} if {@link #type} does
 *                      not accept one ({@link ColumnType.ParameterKind#NONE})
 * @param precision     the resolved {@code precision} parameter, or {@code -1} if {@link #type}
 *                      does not accept one
 * @param scale         the resolved {@code scale} parameter, or {@code -1} if {@link #type} does
 *                      not accept one
 * @param notNull       whether this column rejects {@code null}
 * @param referenceTable the referenced table's logical name, or {@code null} if this attribute is not
 *                      a foreign key
 * @param createdAtColumn whether this is the framework-owned {@code created_at} column —
 *                      never derived from {@link #name}, see above
 * @param updatedAtColumn whether this is the framework-owned {@code updated_at} column —
 *                      never derived from {@link #name}, see above
 * @param externalIdColumn whether this is the framework-owned {@code external_id} column
 *                      — never derived from {@link #name}, see above
 * @param enumClass     the attribute's enum class, or {@code null} for a non-{@link
 *                      ColumnType#ENUM} attribute, or for an {@code ENUM} attribute reported by dialect
 *                      schema introspection — nothing in the database records that a {@code varchar}
 *                      column was declared {@code ENUM}, so introspection leaves it {@code null} on that
 *                      path. The generated registrar fills it for every {@code ENUM} attribute (the
 *                      handler bakes a class literal from the attribute's declared field type). Read
 *                      only by the startup enum validation scan, which iterates registered metadata
 *                      rather than generated code.
 * @param collation     the declared (or, from introspection, the actual non-default) database collation
 *                      of a {@code STRING}/{@code TEXT} column, or {@code null} for none
 *                      ({@code DATABASE-COLLATION-1}); never empty
 */
public record AttributeMeta(
        @NotNull String name,
        @NotNull ColumnType type,
        int length,
        int precision,
        int scale,
        boolean notNull,
        @Nullable String referenceTable,
        boolean createdAtColumn,
        boolean updatedAtColumn,
        boolean externalIdColumn,
        @Nullable Class<? extends Enum<?>> enumClass,
        @Nullable String collation) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code name} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code collation} is empty (none is {@code null}) or is set on a
     *                                  type other than {@code STRING}/{@code TEXT}
     *                                  ({@code DATABASE-COLLATION-1}); or if more than one of {@code
     *                                  createdAtColumn}, {@code updatedAtColumn} and {@code
     *                                  externalIdColumn} is {@code true}
     */
    public AttributeMeta {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        if (collation != null
                && (collation.isEmpty()
                        || (type != ColumnType.STRING && type != ColumnType.TEXT))) {
            throw new IllegalArgumentException(
                    "AttributeMeta '"
                            + name
                            + "': a collation is a non-empty name allowed on STRING and TEXT only"
                            + " (DATABASE-COLLATION-1), got '"
                            + collation
                            + "' on "
                            + type
                            + ".");
        }
        int markerCount =
                (createdAtColumn ? 1 : 0) + (updatedAtColumn ? 1 : 0) + (externalIdColumn ? 1 : 0);
        if (markerCount > 1) {
            throw new IllegalArgumentException(
                    "AttributeMeta '"
                            + name
                            + "': createdAtColumn, updatedAtColumn and externalIdColumn are "
                            + "mutually exclusive — a column cannot be more than one framework-owned marker "
                            + "at the same time.");
        }
    }

    /**
     * Compatibility constructor without {@code collation}, which defaults to {@code null} (none
     * declared). The components and the validation are those of the canonical constructor.
     *
     * @param name              the column name (logical, prefix-free)
     * @param type              the closed logical type
     * @param length            the resolved {@code length} parameter, or {@code -1}
     * @param precision         the resolved {@code precision} parameter, or {@code -1}
     * @param scale             the resolved {@code scale} parameter, or {@code -1}
     * @param notNull           whether this column rejects {@code null}
     * @param referenceTable    the referenced table's logical name, or {@code null} if not a foreign key
     * @param createdAtColumn   whether this is the framework-owned {@code created_at} column
     * @param updatedAtColumn   whether this is the framework-owned {@code updated_at} column
     * @param externalIdColumn  whether this is the framework-owned {@code external_id} column
     * @param enumClass         the attribute's enum class, or {@code null}
     */
    public AttributeMeta(
            @NotNull String name,
            @NotNull ColumnType type,
            int length,
            int precision,
            int scale,
            boolean notNull,
            @Nullable String referenceTable,
            boolean createdAtColumn,
            boolean updatedAtColumn,
            boolean externalIdColumn,
            @Nullable Class<? extends Enum<?>> enumClass) {
        this(
                name,
                type,
                length,
                precision,
                scale,
                notNull,
                referenceTable,
                createdAtColumn,
                updatedAtColumn,
                externalIdColumn,
                enumClass,
                null);
    }

    /**
     * Compatibility constructor of an ordinary attribute that carries a {@code collation} and nothing
     * else special: the three framework-owned markers default to {@code false}, which is the shape the
     * handler's per-field baking uses for a collated column.
     *
     * @param name           the column name (logical, prefix-free)
     * @param type           the closed logical type, {@code STRING} or {@code TEXT}
     * @param length         the resolved {@code length} parameter, or {@code -1}
     * @param precision      the resolved {@code precision} parameter, or {@code -1}
     * @param scale          the resolved {@code scale} parameter, or {@code -1}
     * @param notNull        whether this column rejects {@code null}
     * @param referenceTable the referenced table's logical name, or {@code null} if not a foreign key
     * @param enumClass      the attribute's enum class, or {@code null}
     * @param collation      the declared collation, or {@code null} for none
     */
    public AttributeMeta(
            @NotNull String name,
            @NotNull ColumnType type,
            int length,
            int precision,
            int scale,
            boolean notNull,
            @Nullable String referenceTable,
            @Nullable Class<? extends Enum<?>> enumClass,
            @Nullable String collation) {
        this(
                name,
                type,
                length,
                precision,
                scale,
                notNull,
                referenceTable,
                false,
                false,
                false,
                enumClass,
                collation);
    }

    /**
     * Compatibility constructor without {@code externalIdColumn}, which defaults to {@code false}
     * ({@code DATABASE-CORE-METADATA-9}). The components and the validation are those of the canonical
     * constructor.
     *
     * @param name            the column name (logical, prefix-free)
     * @param type            the closed logical type
     * @param length          the resolved {@code length} parameter, or {@code -1}
     * @param precision       the resolved {@code precision} parameter, or {@code -1}
     * @param scale           the resolved {@code scale} parameter, or {@code -1}
     * @param notNull         whether this column rejects {@code null}
     * @param referenceTable  the referenced table's logical name, or {@code null} if not a foreign key
     * @param createdAtColumn whether this is the framework-owned {@code created_at} column
     * @param updatedAtColumn whether this is the framework-owned {@code updated_at} column
     * @param enumClass       the attribute's enum class, or {@code null}
     * @throws NullPointerException     if {@code name} or {@code type} is {@code null}
     * @throws IllegalArgumentException if both {@code createdAtColumn} and {@code updatedAtColumn} are
     *                                  {@code true}
     */
    public AttributeMeta(
            @NotNull String name,
            @NotNull ColumnType type,
            int length,
            int precision,
            int scale,
            boolean notNull,
            @Nullable String referenceTable,
            boolean createdAtColumn,
            boolean updatedAtColumn,
            @Nullable Class<? extends Enum<?>> enumClass) {
        this(
                name,
                type,
                length,
                precision,
                scale,
                notNull,
                referenceTable,
                createdAtColumn,
                updatedAtColumn,
                false,
                enumClass);
    }

    /**
     * Compatibility constructor without {@code externalIdColumn} and {@code enumClass}, which default
     * to {@code false} and {@code null} ({@code DATABASE-CORE-METADATA-9}): the shape of an ordinary
     * (non-{@code ENUM}) attribute. The remaining components and the validation are those of the
     * canonical constructor.
     *
     * @param name            the column name (logical, prefix-free)
     * @param type            the closed logical type
     * @param length          the resolved {@code length} parameter, or {@code -1}
     * @param precision       the resolved {@code precision} parameter, or {@code -1}
     * @param scale           the resolved {@code scale} parameter, or {@code -1}
     * @param notNull         whether this column rejects {@code null}
     * @param referenceTable  the referenced table's logical name, or {@code null} if not a foreign key
     * @param createdAtColumn whether this is the framework-owned {@code created_at} column
     * @param updatedAtColumn whether this is the framework-owned {@code updated_at} column
     * @throws NullPointerException     if {@code name} or {@code type} is {@code null}
     * @throws IllegalArgumentException if both {@code createdAtColumn} and {@code updatedAtColumn} are
     *                                  {@code true}
     */
    public AttributeMeta(
            @NotNull String name,
            @NotNull ColumnType type,
            int length,
            int precision,
            int scale,
            boolean notNull,
            @Nullable String referenceTable,
            boolean createdAtColumn,
            boolean updatedAtColumn) {
        this(
                name,
                type,
                length,
                precision,
                scale,
                notNull,
                referenceTable,
                createdAtColumn,
                updatedAtColumn,
                null);
    }

    /**
     * Compatibility constructor for an ordinary attribute that DOES carry an {@code enumClass} — the
     * shape the handler's per-field baking uses: {@code createdAtColumn}, {@code updatedAtColumn} and
     * {@code externalIdColumn} default to {@code false} ({@code DATABASE-CORE-METADATA-9}), since a
     * framework-owned column is never enum-typed. The remaining components and the validation are
     * those of the canonical constructor.
     *
     * @param name           the column name (logical, prefix-free)
     * @param type           the closed logical type
     * @param length         the resolved {@code length} parameter, or {@code -1}
     * @param precision      the resolved {@code precision} parameter, or {@code -1}
     * @param scale          the resolved {@code scale} parameter, or {@code -1}
     * @param notNull        whether this column rejects {@code null}
     * @param referenceTable the referenced table's logical name, or {@code null} if not a foreign key
     * @param enumClass      the attribute's enum class, or {@code null}
     * @throws NullPointerException if {@code name} or {@code type} is {@code null}
     */
    public AttributeMeta(
            @NotNull String name,
            @NotNull ColumnType type,
            int length,
            int precision,
            int scale,
            boolean notNull,
            @Nullable String referenceTable,
            @Nullable Class<? extends Enum<?>> enumClass) {
        this(
                name,
                type,
                length,
                precision,
                scale,
                notNull,
                referenceTable,
                false,
                false,
                enumClass);
    }

    /**
     * Compatibility constructor for an ordinary attribute: all three framework-owned markers default to
     * {@code false} and {@code enumClass} to {@code null} ({@code DATABASE-CORE-METADATA-9}). The
     * remaining components and the validation are those of the canonical constructor.
     *
     * @param name           the column name (logical, prefix-free)
     * @param type           the closed logical type
     * @param length         the resolved {@code length} parameter, or {@code -1}
     * @param precision      the resolved {@code precision} parameter, or {@code -1}
     * @param scale          the resolved {@code scale} parameter, or {@code -1}
     * @param notNull        whether this column rejects {@code null}
     * @param referenceTable the referenced table's logical name, or {@code null} if not a foreign key
     * @throws NullPointerException if {@code name} or {@code type} is {@code null}
     */
    public AttributeMeta(
            @NotNull String name,
            @NotNull ColumnType type,
            int length,
            int precision,
            int scale,
            boolean notNull,
            @Nullable String referenceTable) {
        this(name, type, length, precision, scale, notNull, referenceTable, false, false);
    }
}

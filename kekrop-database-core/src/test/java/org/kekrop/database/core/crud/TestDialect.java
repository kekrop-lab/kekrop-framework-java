package org.kekrop.database.core.crud;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * A hand-written {@link Dialect} for {@link CrudExecutorTest}/{@link TableControllerTest}:
 * generates plain, generic SQL text with the standard {@code ?} placeholder and an explicit {@link
 * BindSlot} list — deliberately not a real dialect implementation (that is {@code
 * kekrop-database-postgres}'s job), only enough to exercise {@code CrudExecutor}'s own contract.
 *
 * <p>The schema methods below exist only to satisfy the interface — this suite builds {@code
 * CrudExecutor} directly, never through {@code KekropDatabase.open(...)}, so schema reconciliation
 * never runs against this dialect (precedent: {@code FakeServiceLoaderDialect}'s DML methods, which
 * likewise throw since {@code DialectResolverTest} never exercises them).
 *
 * <p>{@link #pagedSelectSql} IS exercised — by {@link TableControllerTest}'s read-chain
 * happy-path coverage — so, unlike the schema methods above, it is a real (if generic) implementation.
 * {@link #countSql}/{@link #pagedSelectSql} additionally render a {@code WHERE} clause from a
 * {@link WherePredicate} when one is supplied, via {@link #renderWhere} — an exhaustive
 * {@code switch}, the {@code Dialect} contract's own precedent. {@link #updateSql}'s own {@code
 * versionPredicate} parameter reuses the exact same {@link #renderWhere} call, exercised by {@link
 * CrudExecutorVersionTest}.
 */
final class TestDialect implements Dialect {

    /**
     * When non-{@code null} (only via {@link #TestDialect(ColumnType, String)}), {@link #renderWhere}'s
     * {@code In} case renders {@code column = ANY(?)} — one {@link BindSlot.WhereArray} — for exactly
     * this {@link ColumnType}, instead of the default expanded {@code IN (?, ...)} (lets
     * {@code CrudExecutorWhereArrayTest} exercise {@code CrudExecutor}'s {@code BindSlot.WhereArray}
     * bind path end-to-end, through a real {@code Dialect} rather than a hand-built {@code
     * DmlStatement}). {@code null} for the plain no-arg constructor every other suite already uses —
     * their expanded-{@code IN} assertions (e.g. {@code TableControllerTest}'s {@code id IN (?, ?, ?)})
     * are unaffected.
     */
    private final @Nullable ColumnType arrayMappedType;

    /** The {@code createArrayOf} type name to pair with {@link #arrayMappedType}; {@code null} iff it is. */
    private final @Nullable String arrayTypeName;

    TestDialect() {
        this(null, null);
    }

    /**
     * @param arrayMappedType the single {@link ColumnType} to render as {@code = ANY(?)}; {@code null}
     *                        for the ordinary expanded-{@code IN} behavior
     * @param arrayTypeName   the {@code createArrayOf} type name to pair with it; required together with
     *                        {@code arrayMappedType} (both {@code null} or both non-{@code null})
     */
    TestDialect(@Nullable ColumnType arrayMappedType, @Nullable String arrayTypeName) {
        this.arrayMappedType = arrayMappedType;
        this.arrayTypeName = arrayTypeName;
    }

    @Override
    public @NotNull String name() {
        return "test";
    }

    @Override
    public int supportedServerMajorVersion() {
        // Never through KekropDatabase.open() (class Javadoc), so the guard never calls this — this
        // dialect is not a real server implementation, and no test here needs a real answer.
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public @NotNull DmlStatement insertSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        List<BindSlot> slots = new ArrayList<>();
        List<String> columns = new ArrayList<>();
        List<String> placeholders = new ArrayList<>();
        for (AttributeMeta attribute : table.attributes()) {
            columns.add(attribute.name());
            placeholders.add("?");
            slots.add(new BindSlot.Attribute(attribute.name()));
        }
        String sql =
                "INSERT INTO "
                        + physicalTableName
                        + " ("
                        + String.join(", ", columns)
                        + ") VALUES ("
                        + String.join(", ", placeholders)
                        + ")";
        return new DmlStatement(sql, slots);
    }

    @Override
    public @NotNull DmlStatement updateSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate versionPredicate) {
        List<BindSlot> slots = new ArrayList<>();
        List<String> assignments = new ArrayList<>();
        for (AttributeMeta attribute : table.attributes()) {
            assignments.add(attribute.name() + " = ?");
            slots.add(new BindSlot.Attribute(attribute.name()));
        }
        slots.add(new BindSlot.Id());
        StringBuilder sql =
                new StringBuilder(
                        "UPDATE "
                                + physicalTableName
                                + " SET "
                                + String.join(", ", assignments)
                                + " WHERE id = ?");
        if (versionPredicate != null) {
            sql.append(" AND ").append(renderWhere(versionPredicate, slots));
        }
        return new DmlStatement(sql.toString(), slots);
    }

    @Override
    public @NotNull DmlStatement selectByIdSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        String sql = "SELECT * FROM " + physicalTableName + " WHERE id = ?";
        return new DmlStatement(sql, List.of(new BindSlot.Id()));
    }

    @Override
    public @NotNull DmlStatement countSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate where) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM ").append(physicalTableName);
        List<BindSlot> slots = new ArrayList<>();
        if (where != null) {
            sql.append(" WHERE ").append(renderWhere(where, slots));
        }
        return new DmlStatement(sql.toString(), slots);
    }

    @Override
    public @NotNull DmlStatement deleteSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        String sql = "DELETE FROM " + physicalTableName + " WHERE id = ?";
        return new DmlStatement(sql, List.of(new BindSlot.Id()));
    }

    @Override
    public @NotNull DmlStatement upsertSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull String> keyColumns,
            boolean overwrite) {
        throw new UnsupportedOperationException(
                "not exercised: this dialect does not cover upsert");
    }

    @Override
    public @NotNull DmlStatement deleteWhereSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull WherePredicate where) {
        List<BindSlot> slots = new ArrayList<>();
        String sql = "DELETE FROM " + physicalTableName + " WHERE " + renderWhere(where, slots);
        return new DmlStatement(sql, slots);
    }

    @Override
    public @NotNull DmlStatement lockedBatchSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull WherePredicate where,
            int limit) {
        List<BindSlot> slots = new ArrayList<>();
        String sql =
                "SELECT * FROM "
                        + physicalTableName
                        + " WHERE "
                        + renderWhere(where, slots)
                        + " ORDER BY id LIMIT "
                        + limit
                        + " FOR UPDATE";
        return new DmlStatement(sql, slots);
    }

    @Override
    public @NotNull DmlStatement lockedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull WherePredicate where) {
        throw new UnsupportedOperationException(
                "not exercised: this dialect does not cover upsert");
    }

    @Override
    public @NotNull List<@NotNull ActualTable> introspect(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public @NotNull List<@NotNull String> externalIdBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public @NotNull List<@NotNull String> timestampBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public @NotNull DmlStatement pagedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            boolean paged,
            @Nullable WherePredicate where) {
        List<BindSlot> slots = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT * FROM ").append(physicalTableName);
        if (where != null) {
            sql.append(" WHERE ").append(renderWhere(where, slots));
        }
        List<String> orderBy = new ArrayList<>();
        for (SortKey key : sortKeys) {
            orderBy.add(key.column() + " " + key.direction());
        }
        if (!orderBy.isEmpty()) {
            sql.append(" ORDER BY ").append(String.join(", ", orderBy));
        }
        if (paged) {
            sql.append(" LIMIT ? OFFSET ?");
            slots.add(new BindSlot.Limit());
            slots.add(new BindSlot.Offset());
        }
        return new DmlStatement(sql.toString(), slots);
    }

    @Override
    public @NotNull DmlStatement pagedSelectWithTotalSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull SortKey> sortKeys,
            @Nullable WherePredicate where) {
        List<BindSlot> slots = new ArrayList<>();
        StringBuilder sql =
                new StringBuilder("SELECT *, COUNT(*) OVER() AS ")
                        .append(COUNT_TOTAL_COLUMN_ALIAS)
                        .append(" FROM ")
                        .append(physicalTableName);
        if (where != null) {
            sql.append(" WHERE ").append(renderWhere(where, slots));
        }
        List<String> orderBy = new ArrayList<>();
        for (SortKey key : sortKeys) {
            orderBy.add(key.column() + " " + key.direction());
        }
        if (!orderBy.isEmpty()) {
            sql.append(" ORDER BY ").append(String.join(", ", orderBy));
        }
        sql.append(" LIMIT ? OFFSET ?");
        slots.add(new BindSlot.Limit());
        slots.add(new BindSlot.Offset());
        return new DmlStatement(sql.toString(), slots);
    }

    @Override
    public void lockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public void unlockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public void ensureChangeLogHistoryTable(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
            @NotNull Connection connection, @NotNull String tableNamePrefix) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public void recordChangeLogApplied(
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull String id,
            @NotNull String checksum,
            boolean baseline) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    @Override
    public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
        throw new UnsupportedOperationException(
                "TestDialect covers CRUD DML only, not schema reconciliation.");
    }

    /**
     * Renders {@code predicate} as SQL text, appending one {@link BindSlot.WhereValue} to {@code slots}
     * per rendered {@code ?}, left-to-right — an exhaustive {@code switch} over {@link WherePredicate}
     * (the {@code Dialect} contract's own precedent, mirroring how a real dialect must handle it).
     */
    private @NotNull String renderWhere(
            @NotNull WherePredicate predicate, @NotNull List<BindSlot> slots) {
        return switch (predicate) {
            case WherePredicate.And and -> "(" + renderJoined(and.operands(), " AND ", slots) + ")";
            case WherePredicate.Or or -> "(" + renderJoined(or.operands(), " OR ", slots) + ")";
            case WherePredicate.Not not -> "NOT (" + renderWhere(not.operand(), slots) + ")";
            case WherePredicate.All() -> "TRUE";
            case WherePredicate.None() -> "FALSE";
            case WherePredicate.Comparison c -> {
                slots.add(new BindSlot.WhereValue(c.valueIndex()));
                yield c.column() + " " + sqlOperator(c.operator()) + " ?";
            }
            case WherePredicate.In in -> {
                if (in.type().equals(arrayMappedType) && !in.valueIndexes().isEmpty()) {
                    // arrayMappedType/arrayTypeName are paired (both null or both non-null, see the
                    // constructor's own Javadoc); the equals() match above proves arrayMappedType
                    // is
                    // non-null, so arrayTypeName is too — a cross-field invariant the analyzer
                    // cannot see.
                    slots.add(
                            new BindSlot.WhereArray(
                                    in.valueIndexes(),
                                    in.type(),
                                    Objects.requireNonNull(arrayTypeName, "arrayTypeName")));
                    yield in.column() + " = ANY(?)";
                }
                List<String> placeholders = new ArrayList<>();
                for (int index : in.valueIndexes()) {
                    slots.add(new BindSlot.WhereValue(index));
                    placeholders.add("?");
                }
                yield in.column() + " IN (" + String.join(", ", placeholders) + ")";
            }
            case WherePredicate.IsNull n -> n.column() + " IS NULL";
            case WherePredicate.IsNotNull n -> n.column() + " IS NOT NULL";
            // The JSONB operators are PostgreSQL SQL; their rendering is pinned in
            // kekrop-database-postgres.
            case WherePredicate.Contains _,
                    WherePredicate.ContainedBy _,
                    WherePredicate.HasKey _,
                    WherePredicate.HasAnyKey _,
                    WherePredicate.HasAllKeys _,
                    WherePredicate.PathComparison _,
                    WherePredicate.PathIn _,
                    WherePredicate.PathIsNull _,
                    WherePredicate.PathIsNotNull _ ->
                    throw new UnsupportedOperationException(
                            "TestDialect does not render JSONB predicates.");
        };
    }

    private @NotNull String renderJoined(
            @NotNull List<@NotNull WherePredicate> operands,
            @NotNull String separator,
            @NotNull List<BindSlot> slots) {
        List<String> rendered = new ArrayList<>();
        for (WherePredicate operand : operands) {
            rendered.add(renderWhere(operand, slots));
        }
        return String.join(separator, rendered);
    }

    private static @NotNull String sqlOperator(@NotNull WherePredicate.Operator operator) {
        return switch (operator) {
            case EQ -> "=";
            case NOT_EQ -> "<>";
            case LT -> "<";
            case LTE -> "<=";
            case GT -> ">";
            case GTE -> ">=";
            case LIKE -> "LIKE";
            case ILIKE -> "ILIKE";
        };
    }
}

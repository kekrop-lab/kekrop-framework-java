package org.kekrop.database.postgres;

import com.google.auto.service.AutoService;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.SortDirection;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.IdColumnState;
import org.kekrop.database.core.schema.NamedForeignKey;
import org.kekrop.database.core.schema.NamedIndex;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * The first {@link Dialect} implementation (fact DATABASE-POSTGRES-STRUCTURE-1): PostgreSQL
 * DML/DDL rendering plus logical-to-physical type mapping. Registered for {@link
 * java.util.ServiceLoader} discovery via {@link AutoService @AutoService(Dialect.class)}
 * ({@code DATABASE-POSTGRES-STRUCTURE-4}).
 *
 * <p><b>Stateless and thread-safe</b>, per the {@link Dialect} implementation contract: no mutable
 * instance state, and a public no-arg constructor (the implicit one, since no constructor is declared).
 *
 * <p>Introspection reads {@code pg_catalog} exclusively ({@code DATABASE-POSTGRES-INTROSPECT-1}); objects the neutral model cannot represent are reported unmatchable ({@code DATABASE-POSTGRES-UNMATCHABLE-1}); an {@code @Index.where} predicate round-trips via {@code COMMENT ON INDEX} ({@code DATABASE-POSTGRES-DDL-14}, {@code DATABASE-POSTGRES-INTROSPECT-13}).
 */
@AutoService(Dialect.class)
public final class PostgresDialect implements Dialect {

    /** The dialect's selection key. */
    public static final @NotNull String NAME = "postgres";

    /** PostgreSQL's identifier length limit, in bytes — measured in UTF-8 bytes, never characters (a
     * name is not guaranteed ASCII: {@code @Table(name = ...)}/{@code @Attribute(name = ...)} accept
     * arbitrary strings, and non-ASCII characters cost more than one byte each). */
    private static final int MAX_IDENTIFIER_LENGTH = 63;

    /**
     * The PostgreSQL major version this dialect is built and tested against,
     * matching this project's own IT/CI rigs (see facts
     * DATABASE-POSTGRES-STRUCTURE-5 and DATABASE-POSTGRES-STRUCTURE-6).
     */
    private static final int SUPPORTED_SERVER_MAJOR_VERSION = 18;

    /** The framework-owned optimistic-locking column's fixed name (same literal as {@code CrudExecutor}). */
    private static final String VERSION_COLUMN = "version";

    @Override
    public @NotNull String name() {
        return NAME;
    }

    @Override
    public int supportedServerMajorVersion() {
        return SUPPORTED_SERVER_MAJOR_VERSION;
    }

    // ------------------------------------------------------------------------------------------------
    // DML
    // ------------------------------------------------------------------------------------------------

    @Override
    public @NotNull DmlStatement insertSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        if (table.attributes().isEmpty()) {
            // An id-only entity (framework-owned surrogate id, zero user @Attribute fields —
            // nothing in
            // the contract forbids that shape) has no columns to list: naive rendering would
            // produce
            // "INSERT INTO t () VALUES ()", which PostgreSQL rejects as a syntax error.
            // PostgreSQL's own
            // no-column insert form is DEFAULT VALUES.
            return new DmlStatement(
                    "INSERT INTO " + physicalTableName + " DEFAULT VALUES", List.of());
        }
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
        if (table.attributes().isEmpty()) {
            // Unlike insertSql's DEFAULT VALUES escape, a full-row UPDATE with zero SET assignments
            // has
            // no valid SQL shape at all — rendering "UPDATE t SET  WHERE id = ?" is a syntax error
            // PostgreSQL would reject. An id-only entity has nothing for save()'s UPDATE branch to
            // rewrite, so this fails fast with an addressed message instead of shipping broken SQL
            // to
            // the driver (CrudExecutor.update() calls this before preparing any statement, so the
            // failure surfaces before any I/O, consistent with this class's other contract checks,
            // e.g.
            // renderAddForeignKey's null-referenceTable guard).
            throw new KekropDatabaseException(
                    "updateSql() has nothing to update for table '"
                            + physicalTableName
                            + "': its "
                            + "TableMeta carries no attributes() — an id-only entity (surrogate id plus "
                            + "zero user @Attribute fields) has no columns for a full-row UPDATE.");
        }
        List<BindSlot> slots = new ArrayList<>();
        List<String> assignments = new ArrayList<>();
        for (AttributeMeta attribute : table.attributes()) {
            assignments.add(attribute.name() + " = ?");
            slots.add(new BindSlot.Attribute(attribute.name()));
        }
        slots.add(new BindSlot.Id());
        StringBuilder sql =
                new StringBuilder("UPDATE ")
                        .append(physicalTableName)
                        .append(" SET ")
                        .append(String.join(", ", assignments))
                        .append(" WHERE ")
                        .append(BindSlot.Id.COLUMN_NAME)
                        .append(" = ?");
        if (versionPredicate != null) {
            // The optimistic-locking conflict check, rendered through the same renderWhere switch
            // as countSql/pagedSelectSql's own @Nullable WherePredicate (precedent) — always
            // after the id placeholder above, since the predicate always AND-extends that same
            // WHERE
            // clause.
            sql.append(" AND ").append(renderWhere(versionPredicate, slots));
        }
        return new DmlStatement(sql.toString(), slots);
    }

    @Override
    public @NotNull DmlStatement selectByIdSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        String sql =
                "SELECT * FROM " + physicalTableName + " WHERE " + BindSlot.Id.COLUMN_NAME + " = ?";
        return new DmlStatement(sql, List.of(new BindSlot.Id()));
    }

    @Override
    public @NotNull DmlStatement countSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @Nullable WherePredicate where) {
        List<BindSlot> slots = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM ").append(physicalTableName);
        if (where != null) {
            sql.append(" WHERE ").append(renderWhere(where, slots));
        }
        return new DmlStatement(sql.toString(), slots);
    }

    @Override
    public @NotNull DmlStatement deleteSql(
            @NotNull String physicalTableName, @NotNull TableMeta table) {
        String sql =
                "DELETE FROM " + physicalTableName + " WHERE " + BindSlot.Id.COLUMN_NAME + " = ?";
        return new DmlStatement(sql, List.of(new BindSlot.Id()));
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
    public @NotNull DmlStatement upsertSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull List<@NotNull String> keyColumns,
            boolean overwrite) {
        if (keyColumns.isEmpty()) {
            throw new KekropDatabaseException(
                    "upsertSql() needs at least one conflict-key column for table '"
                            + physicalTableName
                            + "'.");
        }
        List<BindSlot> slots = new ArrayList<>();
        List<String> columns = new ArrayList<>();
        List<String> placeholders = new ArrayList<>();
        List<String> assignments = new ArrayList<>();
        for (AttributeMeta attribute : table.attributes()) {
            String column = attribute.name();
            columns.add(column);
            placeholders.add("?");
            slots.add(new BindSlot.Attribute(column));
            if (attribute.createdAtColumn() || attribute.externalIdColumn()) {
                // Set once by the insert and never rewritten by an update of the same row.
                continue;
            }
            if (VERSION_COLUMN.equals(column)) {
                // Qualified by the table name: in DO UPDATE an unqualified column is ambiguous with
                // EXCLUDED's, and the old value is the one to increment.
                assignments.add(column + " = " + physicalTableName + "." + column + " + 1");
            } else {
                assignments.add(column + " = EXCLUDED." + column);
            }
        }
        StringBuilder sql =
                new StringBuilder("INSERT INTO ")
                        .append(physicalTableName)
                        .append(" (")
                        .append(String.join(", ", columns))
                        .append(") VALUES (")
                        .append(String.join(", ", placeholders))
                        .append(") ON CONFLICT (")
                        .append(String.join(", ", keyColumns))
                        .append(") ");
        if (overwrite && !assignments.isEmpty()) {
            sql.append("DO UPDATE SET ").append(String.join(", ", assignments));
        } else {
            sql.append("DO NOTHING");
        }
        // xmax = 0 on a row returned by INSERT ... ON CONFLICT DO UPDATE tells a freshly inserted
        // row from
        // an updated one (an update stamps the updating transaction's id into xmax).
        sql.append(" RETURNING *, (xmax = 0) AS ").append(UPSERT_INSERTED_COLUMN_ALIAS);
        return new DmlStatement(sql.toString(), slots);
    }

    @Override
    public @NotNull DmlStatement lockedSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull WherePredicate where) {
        List<BindSlot> slots = new ArrayList<>();
        String sql =
                "SELECT * FROM "
                        + physicalTableName
                        + " WHERE "
                        + renderWhere(where, slots)
                        + " FOR UPDATE";
        return new DmlStatement(sql, slots);
    }

    @Override
    public @NotNull DmlStatement lockedBatchSelectSql(
            @NotNull String physicalTableName,
            @NotNull TableMeta table,
            @NotNull WherePredicate where,
            int limit) {
        if (limit < 1) {
            throw new KekropDatabaseException(
                    "lockedBatchSelectSql() needs a row limit of at least 1 for table '"
                            + physicalTableName
                            + "', got "
                            + limit
                            + ".");
        }
        List<BindSlot> slots = new ArrayList<>();
        // The limit is an int rendered into the text, so it cannot inject anything and PostgreSQL
        // locks only
        // the rows the limited select returns.
        String sql =
                "SELECT * FROM "
                        + physicalTableName
                        + " WHERE "
                        + renderWhere(where, slots)
                        + " ORDER BY "
                        + BindSlot.Id.COLUMN_NAME
                        + " LIMIT "
                        + limit
                        + " FOR UPDATE";
        return new DmlStatement(sql, slots);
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
            // NULLS LAST is rendered explicitly on every key: PostgreSQL's default
            // flips to NULLS FIRST on DESC, which would otherwise break the framework-wide "NULLs
            // always sort last" rule.
            orderBy.add(key.column() + " " + sqlDirection(key.direction()) + " NULLS LAST");
        }
        sql.append(" ORDER BY ").append(String.join(", ", orderBy));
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
            // Same NULLS LAST rule as pagedSelectSql — see that method's own comment.
            orderBy.add(key.column() + " " + sqlDirection(key.direction()) + " NULLS LAST");
        }
        sql.append(" ORDER BY ").append(String.join(", ", orderBy));
        // Always paged (Dialect#pagedSelectWithTotalSql's own contract) — unlike pagedSelectSql,
        // this
        // method has no unpaged shape.
        sql.append(" LIMIT ? OFFSET ?");
        slots.add(new BindSlot.Limit());
        slots.add(new BindSlot.Offset());
        return new DmlStatement(sql.toString(), slots);
    }

    private static @NotNull String sqlDirection(@NotNull SortDirection direction) {
        return switch (direction) {
            case ASC -> "ASC";
            case DESC -> "DESC";
        };
    }

    /**
     * Renders {@code predicate} as SQL text, appending one {@link BindSlot} to {@code slots} per rendered
     * {@code ?}, left-to-right — an exhaustive {@code switch} over {@link WherePredicate} (the {@link
     * Dialect} contract's own precedent). {@code All}/{@code None} render as the SQL literals
     * {@code TRUE}/{@code FALSE}, needing no bind slot.
     *
     * <p>{@code LIKE} and {@code ILIKE} render with the pattern as a bound parameter and no {@code ESCAPE}
     * clause, so the backslash is the escape character ({@code DATABASE-POSTGRES-WHERE-17}).
     *
     * <p>The JSONB nodes render as the {@code jsonb} operators {@code @>}, {@code <@}, {@code ?},
     * {@code ?|}, {@code ?&} and the text accessor {@code #>>}, in operator form so a GIN index stays
     * usable ({@code DATABASE-POSTGRES-WHERE-13} to {@code DATABASE-POSTGRES-WHERE-15}); an empty
     * {@code PathIn} renders {@code FALSE} with no slot, path slot included.
     *
     * @param predicate the resolved tree to render
     * @param slots     receives one slot per rendered placeholder, in text order
     * @return the SQL text of {@code predicate}
     */
    private static @NotNull String renderWhere(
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
            case WherePredicate.In in -> renderIn(in, slots);
            case WherePredicate.IsNull n -> n.column() + " IS NULL";
            case WherePredicate.IsNotNull n -> n.column() + " IS NOT NULL";
            case WherePredicate.Contains c -> {
                slots.add(new BindSlot.WhereValue(c.valueIndex()));
                yield c.column() + " @> ?::jsonb";
            }
            case WherePredicate.ContainedBy c -> {
                slots.add(new BindSlot.WhereValue(c.valueIndex()));
                yield c.column() + " <@ ?::jsonb";
            }
            // The key-existence operators contain a literal '?': PgJDBC reads '??' in a prepared
            // statement
            // as that one operator character, not a placeholder, so the escape adds no slot
            // (DATABASE-POSTGRES-WHERE-14). The operator form, not jsonb_exists*, keeps a GIN index
            // usable.
            case WherePredicate.HasKey k -> {
                slots.add(new BindSlot.WhereValue(k.valueIndex()));
                yield k.column() + " ?? ?";
            }
            case WherePredicate.HasAnyKey k -> {
                slots.add(new BindSlot.WhereArray(k.keyIndexes(), ColumnType.TEXT, "text"));
                yield k.column() + " ??| ?";
            }
            case WherePredicate.HasAllKeys k -> {
                slots.add(new BindSlot.WhereArray(k.keyIndexes(), ColumnType.TEXT, "text"));
                yield k.column() + " ??& ?";
            }
            case WherePredicate.PathComparison p -> {
                String accessor = pathAccessor(p.column(), p.pathIndexes(), slots);
                slots.add(new BindSlot.WhereValue(p.valueIndex()));
                yield accessor + " " + sqlOperator(p.operator()) + " ?";
            }
            case WherePredicate.PathIsNull p ->
                    pathAccessor(p.column(), p.pathIndexes(), slots) + " IS NULL";
            case WherePredicate.PathIsNotNull p ->
                    pathAccessor(p.column(), p.pathIndexes(), slots) + " IS NOT NULL";
            case WherePredicate.PathIn p -> {
                if (p.valueIndexes().isEmpty()) {
                    // No slot at all, the path slot included: nothing is bound for a predicate that
                    // is FALSE.
                    yield "FALSE";
                }
                String accessor = pathAccessor(p.column(), p.pathIndexes(), slots);
                slots.add(new BindSlot.WhereArray(p.valueIndexes(), ColumnType.TEXT, "text"));
                yield accessor + " = ANY(?)";
            }
        };
    }

    /** The parenthesized text accessor {@code (column #>> ?)}, its path bound as one {@code text[]} slot. */
    private static @NotNull String pathAccessor(
            @NotNull String column,
            @NotNull List<@NotNull Integer> pathIndexes,
            @NotNull List<BindSlot> slots) {
        slots.add(new BindSlot.WhereArray(pathIndexes, ColumnType.TEXT, "text"));
        return "(" + column + " #>> ?)";
    }

    /**
     * Renders {@link WherePredicate.In}: {@code FALSE} for an empty value list (matches no
     * row — valid SQL needing no bind slot, unlike an empty {@code IN}, which PostgreSQL rejects as a
     * syntax error, and unlike an empty array parameter, which would need a bind slot this predicate has
     * nothing to fill); otherwise {@code column = ANY(?)} as ONE {@link BindSlot.WhereArray} for a {@link
     * ColumnType} {@link #arrayElementTypeName} maps (uncapped — one array bind, whatever the list's own
     * size), or the original expanded {@code column IN (?, ?, ...)} — one {@link BindSlot.WhereValue} per
     * entry — for a {@link ColumnType} it does not map (the closed set: facts
     * DATABASE-POSTGRES-WHERE-8 and DATABASE-POSTGRES-WHERE-9).
     */
    private static @NotNull String renderIn(
            @NotNull WherePredicate.In in, @NotNull List<BindSlot> slots) {
        if (in.valueIndexes().isEmpty()) {
            return "FALSE";
        }
        String arrayTypeName = arrayElementTypeName(in.type());
        if (arrayTypeName != null) {
            slots.add(new BindSlot.WhereArray(in.valueIndexes(), in.type(), arrayTypeName));
            return in.column() + " = ANY(?)";
        }
        List<String> placeholders = new ArrayList<>();
        for (int index : in.valueIndexes()) {
            slots.add(new BindSlot.WhereValue(index));
            placeholders.add("?");
        }
        return in.column() + " IN (" + String.join(", ", placeholders) + ")";
    }

    /**
     * The {@code createArrayOf} array-element type name for a {@link ColumnType} with an array mapping,
     * or {@code null} for one without — the closed split: {@code STRING}/{@code TEXT}/{@code INT}/{@code LONG}/{@code
     * BOOL}/{@code DECIMAL}/{@code ENUM} map (every one of them already binds its SCALAR {@code ?} with its Java value
     * passed through {@code CrudExecutor.bindableValueOf} completely unconverted or, for {@code ENUM},
     * converted to a plain {@code String} — exactly the JDBC-standard object shapes {@code createArrayOf}
     * is documented to accept natively); {@code TIMESTAMP}/{@code DATE} do NOT, deliberately deferred
     * rather than guessed: {@code TIMESTAMP}'s scalar bind already needs the {@code Instant} → {@code
     * java.sql.Timestamp} conversion {@code bindableValueOf} applies precisely because PgJDBC
     * accepts no JSR-310 type for {@code timestamptz}, and whether {@code createArrayOf} accepts a {@code
     * Timestamp[]} for a {@code timestamptz[]} array the identical way is unverified; {@code DATE} has no
     * such conversion at all today (its scalar bind passes the driver an unconverted {@code LocalDate} via
     * {@code setObject(..., Types.DATE)}, relying on a per-call {@code sqlType} hint {@code createArrayOf}
     * has no equivalent of). Proving either against a real server is {@code kekrop-database-e2e}'s job
     * — extending this mapping to either type
     * waits for that proof, it is not a guess made here. {@code JSONB} has no mapping either: its scalar
     * bind carries a driver-level SQL type ({@code Types.OTHER}) that {@code createArrayOf} has no way to
     * take ({@code DATABASE-POSTGRES-WHERE-10}); {@code UUID} has no mapping either, for the same reason
     * ({@code DATABASE-POSTGRES-WHERE-9}, {@code DATABASE-POSTGRES-WHERE-10}). Deliberately a SEPARATE, narrower
     * mapping from {@link #physicalType} (DDL rendering): {@code DATABASE-POSTGRES-WHERE-11}.
     *
     * @param type the column's logical type
     * @return the bare PostgreSQL element type name, or {@code null} when {@code type} keeps the expanded
     *         {@code IN (?, ?, ...)} form
     */
    private static @Nullable String arrayElementTypeName(@NotNull ColumnType type) {
        return switch (type) {
            case STRING, ENUM -> "varchar";
            case TEXT -> "text";
            case INT -> "int4";
            case LONG -> "int8";
            case BOOL -> "bool";
            case DECIMAL -> "numeric";
            // JSONB and UUID bind with their own SQL type (OTHER), a per-call hint createArrayOf
            // lacks.
            // BYTES never reaches a condition (DATABASE-CORE-WHERE-22), so it has no array form.
            case TIMESTAMP, DATE, JSONB, UUID, BYTES -> null;
        };
    }

    private static @NotNull String renderJoined(
            @NotNull List<@NotNull WherePredicate> operands,
            @NotNull String separator,
            @NotNull List<BindSlot> slots) {
        List<String> rendered = new ArrayList<>();
        for (WherePredicate operand : operands) {
            rendered.add(renderWhere(operand, slots));
        }
        return String.join(separator, rendered);
    }

    /**
     * The SQL spelling of a comparison operator. The {@code switch} is exhaustive, so a new
     * {@link WherePredicate.Operator} constant is a compile error here, not an unrendered operator.
     * {@code ILIKE} is PostgreSQL's case-insensitive {@code LIKE}.
     *
     * @param operator the operator of a {@code Comparison} or {@code PathComparison} node
     * @return the SQL operator token
     */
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

    // ------------------------------------------------------------------------------------------------
    // Schema
    // ------------------------------------------------------------------------------------------------

    @Override
    public @NotNull List<@NotNull ActualTable> introspect(
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException {
        List<ActualTable> result = new ArrayList<>();
        // Read once per introspect() call, not once per table/index: whether the connected server's
        // pg_index carries indnullsnotdistinct (PostgreSQL >= 15, widened)
        // does not change mid-pass, and probing it per-index would be wasted round-trips.
        boolean nullsNotDistinctSupported = supportsNullsNotDistinct(connection);
        // Case-insensitive comparison, PostgreSQL folds an unquoted physical table
        // name to lower case, but tableNamePrefix is the configured value exactly as the user wrote
        // it
        // (KekropDatabaseConfig requires no casing). A prefix containing uppercase letters would
        // otherwise never match, silently dropping the table from every introspection pass and
        // making
        // every open after the first fail with "relation already exists". regionMatches(true, ...)
        // compares per-char case-insensitively (per Character.toUpperCase/toLowerCase), unlike
        // folding
        // both sides via toLowerCase(Locale.ROOT) and then slicing by the ORIGINAL prefix length —
        // a
        // fold that changes a code unit count (e.g. İ folding to two code units) would otherwise
        // mis-strip; regionMatches never does the folding step, so that trap does not exist here.
        for (TableRef tableRef : listTables(connection)) {
            if (!tableRef.name()
                    .regionMatches(true, 0, tableNamePrefix, 0, tableNamePrefix.length())) {
                continue;
            }
            result.add(
                    introspectTable(
                            connection, tableRef, tableNamePrefix, nullsNotDistinctSupported));
        }
        return result;
    }

    /**
     * {@code CREATE EXTENSION IF NOT EXISTS pg_trgm}, the prerequisite of a {@code gin_trgm_ops} index
     * ({@code DATABASE-POSTGRES-DDL-24}). Idempotent, so it is safe on every open; it carries no schema
     * clause and no {@code CASCADE}. No method of this dialect renders a statement that drops the
     * extension ({@code DATABASE-CORE-RECONCILE-26}).
     *
     * @return the single statement
     */
    @Override
    public @NotNull List<@NotNull String> trigramSupportDdl() {
        return List.of("CREATE EXTENSION IF NOT EXISTS pg_trgm");
    }

    /**
     * Asks the connected database's own {@code pg_collation}, never a list kept here, so a collation of
     * the server build or one an administrator created counts ({@code DATABASE-POSTGRES-COLLATION-3}).
     * A name listed only for another encoding ({@code collencoding}) is not usable here and counts as
     * absent.
     */
    @Override
    public boolean collationExists(@NotNull Connection connection, @NotNull String collation)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT 1 FROM pg_catalog.pg_collation WHERE collname = ? "
                                + "AND collencoding IN (-1, pg_char_to_encoding(getdatabaseencoding()))")) {
            statement.setString(1, collation);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    @Override
    public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
        return switch (operation) {
            case SchemaOperation.CreateTable createTable -> List.of(renderCreateTable(createTable));
            case SchemaOperation.AddColumn addColumn ->
                    List.of(
                            "ALTER TABLE "
                                    + addColumn.table()
                                    + " ADD COLUMN "
                                    + columnDefinition(addColumn.column()));
            case SchemaOperation.DropColumn dropColumn ->
                    List.of(
                            "ALTER TABLE "
                                    + dropColumn.table()
                                    + " DROP COLUMN "
                                    + dropColumn.column());
            case SchemaOperation.AlterColumnLength alter ->
                    List.of(
                            "ALTER TABLE "
                                    + alter.table()
                                    + " ALTER COLUMN "
                                    + alter.column().name()
                                    + " TYPE "
                                    + physicalType(alter.column())
                                    + collateClause(alter.column()));
            case SchemaOperation.AlterColumnNotNull alter ->
                    List.of(
                            "ALTER TABLE "
                                    + alter.table()
                                    + " ALTER COLUMN "
                                    + alter.column()
                                    + " "
                                    + (alter.notNull() ? "SET NOT NULL" : "DROP NOT NULL"));
            case SchemaOperation.BackfillColumn backfill ->
                    List.of(
                            "UPDATE "
                                    + backfill.table()
                                    + " SET "
                                    + backfill.column().name()
                                    + " = "
                                    + renderLiteral(backfill.column(), backfill.value())
                                    + " WHERE "
                                    + backfill.column().name()
                                    + " IS NULL");
            case SchemaOperation.BackfillGeneratedExternalId backfill ->
                    externalIdBackfillDdl(backfill.table(), backfill.column());
            case SchemaOperation.BackfillGeneratedTimestamp backfill ->
                    timestampBackfillDdl(backfill.table(), backfill.column());
            case SchemaOperation.SetNotNull setNotNull ->
                    List.of(
                            "ALTER TABLE "
                                    + setNotNull.table()
                                    + " ALTER COLUMN "
                                    + setNotNull.column()
                                    + " SET NOT NULL");
            case SchemaOperation.CreateIndex createIndex ->
                    renderCreateIndexStatements(createIndex);
            case SchemaOperation.DropIndex dropIndex ->
                    List.of("DROP INDEX " + dropIndex.indexName());
            case SchemaOperation.AddForeignKey addForeignKey ->
                    List.of(renderAddForeignKey(addForeignKey));
            case SchemaOperation.DropForeignKey dropForeignKey ->
                    List.of(
                            "ALTER TABLE "
                                    + dropForeignKey.table()
                                    + " DROP CONSTRAINT "
                                    + dropForeignKey.constraintName());
            case SchemaOperation.DropTable dropTable -> List.of("DROP TABLE " + dropTable.table());
        };
    }

    /**
     * {@code UPDATE <table> SET external_id = uuidv7::text WHERE external_id IS NULL}: the database generates each existing row's own fresh per-row value via
     * its native {@code uuidv7} — never a single Java-side literal shared across every row, the reason
     * this rendering needs its own {@link Dialect#externalIdBackfillDdl} method rather than {@link
     * #renderLiteral}'s generic literal-substitution shape. {@code uuidv7} exists on every server this
     * dialect supports (PostgreSQL {@value #SUPPORTED_SERVER_MAJOR_VERSION}, the framework's one supported
     * major, {@link #SUPPORTED_SERVER_MAJOR_VERSION}) — no version-branching; re-checked whenever the
     * supported major moves. {@code ::text} cast matches the column's own physical {@code varchar} storage
     * (the external-id column is text, not a {@code UUID} attribute) — {@code uuidv7} itself returns
     * PostgreSQL's native {@code uuid} type, which round-trips to the canonical lowercase hyphenated
     * 36-char form on cast, matching {@link org.kekrop.database.core.crud.CrudExecutor}'s own Java-side
     * generator's output shape exactly.
     */
    @Override
    public @NotNull List<@NotNull String> externalIdBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        return List.of(
                "UPDATE "
                        + physicalTableName
                        + " SET "
                        + column.name()
                        + " = uuidv7()::text WHERE "
                        + column.name()
                        + " IS NULL");
    }

    /**
     * {@code UPDATE <table> SET <column> = now WHERE <column> IS NULL}: the database's own current transaction timestamp, via its native {@code now} — never
     * a Java-side {@code Instant.now} literal, since the framework-owned {@code created_at}/{@code
     * updated_at} columns' whole point (the framework-owned exemption, exactly like
     * {@code external_id}) is that their value comes from the database's own clock. Unlike {@link
     * #externalIdBackfillDdl}, every row this single {@code UPDATE} backfills legitimately shares the
     * SAME value — {@code now} is stable within one statement/transaction in PostgreSQL, and there is
     * no per-row-uniqueness requirement for a timestamp the way there is for {@code external_id} — so no
     * {@code ::cast} is needed either: {@code now} already returns {@code timestamptz}, the exact
     * physical storage {@link ColumnType#TIMESTAMP} maps to ({@link #physicalType}).
     */
    @Override
    public @NotNull List<@NotNull String> timestampBackfillDdl(
            @NotNull String physicalTableName, @NotNull AttributeMeta column) {
        return List.of(
                "UPDATE "
                        + physicalTableName
                        + " SET "
                        + column.name()
                        + " = now() WHERE "
                        + column.name()
                        + " IS NULL");
    }

    // ------------------------------------------------------------------------------------------------
    // Change-log runtime
    // ------------------------------------------------------------------------------------------------

    /** The history table's own logical name — {@link #historyTableName} applies the configured prefix,
     * exactly like every model table's physical name; mirrors {@link
     * org.kekrop.database.core.changelog.ChangeLogRunner#HISTORY_TABLE_LOGICAL_NAME}. */
    private static final String HISTORY_TABLE_LOGICAL_NAME = "schema_history";

    private static @NotNull String historyTableName(@NotNull String tableNamePrefix) {
        return tableNamePrefix + HISTORY_TABLE_LOGICAL_NAME;
    }

    /**
     * {@code pg_advisory_lock(hashtext(<databaseName>:<tableNamePrefix>)::bigint)} — a PostgreSQL
     * session-scoped advisory lock, keyed off the registry name and table-name prefix
     * together ({@code DATABASE-POSTGRES-CHANGELOG-2}). {@code hashtext} returns {@code int4}; the
     * explicit {@code ::bigint} cast avoids relying on implicit overload resolution between {@code
     * pg_advisory_lock(bigint)} and the two-int-argument overload. Blocks until acquired — a session
     * already holding the lock is released only by {@link #unlockChangeLog} or by that session ending.
     */
    @Override
    public void lockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT pg_advisory_lock(hashtext(?)::bigint)")) {
            statement.setString(1, lockKey(databaseName, tableNamePrefix));
            statement.execute();
        }
    }

    /** {@code pg_advisory_unlock}, the exact counterpart of {@link #lockChangeLog} — same key. */
    @Override
    public void unlockChangeLog(
            @NotNull Connection connection,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT pg_advisory_unlock(hashtext(?)::bigint)")) {
            statement.setString(1, lockKey(databaseName, tableNamePrefix));
            statement.execute();
        }
    }

    private static @NotNull String lockKey(
            @NotNull String databaseName, @NotNull String tableNamePrefix) {
        return databaseName + ":" + tableNamePrefix;
    }

    /**
     * {@code CREATE TABLE IF NOT EXISTS} the history table: {@code id} is the primary key —
     * shares one id-space between a {@link org.kekrop.database.core.changelog.ChangeLogRelease#id()} and
     * a {@link org.kekrop.database.core.changelog.ChangeLogEntry#id()} (see {@code
     * ChangeLogRunner}'s class Javadoc); {@code checksum} is never null; {@code applied_at} defaults
     * to {@code now} so a caller never has to supply it; {@code baseline} defaults to {@code false}.
     * Plain hand-written DDL, deliberately outside the neutral {@code SchemaOperation}/{@code ddl(...)}
     * model — this table is framework plumbing, never part of the user's own model {@code
     * SchemaReconciler} diffs (and is additionally protected from orphan-table dropping regardless, via
     * {@code KekropDatabase.reconcileSchema}'s own {@code alwaysKnownPhysicalNames} argument to {@link
     * org.kekrop.database.core.schema.SchemaReconciler#reconcile(Dialect, Connection,
     * org.kekrop.database.core.config.KekropDatabaseConfig, java.util.Set)}).
     */
    @Override
    public void ensureChangeLogHistoryTable(
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException {
        String sql =
                "CREATE TABLE IF NOT EXISTS "
                        + historyTableName(tableNamePrefix)
                        + " ("
                        + "id TEXT NOT NULL PRIMARY KEY, "
                        + "checksum TEXT NOT NULL, "
                        + "applied_at TIMESTAMPTZ NOT NULL DEFAULT now(), "
                        + "baseline BOOLEAN NOT NULL DEFAULT false)";
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    /** Reads every row of the history table {@link #ensureChangeLogHistoryTable} created — called only
     * after that method has already run on the same connection (the {@link
     * Dialect#appliedChangeLogEntries} contract). */
    @Override
    public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException {
        String sql =
                "SELECT id, checksum, applied_at, baseline FROM "
                        + historyTableName(tableNamePrefix);
        List<AppliedChangeLogEntry> entries = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                entries.add(
                        new AppliedChangeLogEntry(
                                rs.getString("id"),
                                rs.getString("checksum"),
                                rs.getTimestamp("applied_at").toInstant(),
                                rs.getBoolean("baseline")));
            }
        }
        return entries;
    }

    /** {@code INSERT}s one history row. */
    @Override
    public void recordChangeLogApplied(
            @NotNull Connection connection,
            @NotNull String tableNamePrefix,
            @NotNull String id,
            @NotNull String checksum,
            boolean baseline)
            throws SQLException {
        String sql =
                "INSERT INTO "
                        + historyTableName(tableNamePrefix)
                        + " (id, checksum, baseline) VALUES (?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, id);
            statement.setString(2, checksum);
            statement.setBoolean(3, baseline);
            statement.execute();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Change-log declarative operation rendering
    // ------------------------------------------------------------------------------------------------

    /**
     * Renders one declarative {@link ChangeLogOperation} into SQL text. {@link
     * ChangeLogOperation.RenameColumn}/{@link ChangeLogOperation.RenameTable}/{@link
     * ChangeLogOperation.DropColumn}/{@link ChangeLogOperation.DropTable}/{@link
     * ChangeLogOperation.ChangeType} each render to exactly one statement; {@link
     * ChangeLogOperation.AddColumn} renders the add-nullable -&gt; backfill -&gt; {@code SetNotNull}
     * triple ({@link #renderChangeLogAddColumn}), reusing this same class's own {@link SchemaOperation}
     * rendering for every step of it rather than duplicating the shape.
     */
    @Override
    public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
        return switch (operation) {
            case ChangeLogOperation.RenameColumn rename ->
                    List.of(
                            "ALTER TABLE "
                                    + rename.table()
                                    + " RENAME COLUMN "
                                    + rename.from()
                                    + " TO "
                                    + rename.to());
            case ChangeLogOperation.RenameTable rename ->
                    List.of("ALTER TABLE " + rename.from() + " RENAME TO " + rename.to());
            case ChangeLogOperation.DropColumn drop ->
                    List.of("ALTER TABLE " + drop.table() + " DROP COLUMN " + drop.column());
            case ChangeLogOperation.DropTable drop -> List.of("DROP TABLE " + drop.table());
            case ChangeLogOperation.AddColumn addColumn -> renderChangeLogAddColumn(addColumn);
            case ChangeLogOperation.ChangeType changeType ->
                    List.of(
                            "ALTER TABLE "
                                    + changeType.table()
                                    + " ALTER COLUMN "
                                    + changeType.column()
                                    + " TYPE "
                                    + physicalType(changeType.to())
                                    // COLLATE sits between the type and USING; a retyped column
                                    // keeps its declared collation right after the entry runs
                                    // (DATABASE-POSTGRES-CHANGELOG-8).
                                    + collateClause(changeType.to())
                                    + " USING ("
                                    + changeType.using()
                                    + ")");
        };
    }

    /**
     * Renders an {@code add-column} entry as a statement triple: {@code ADD COLUMN} nullable first (so it
     * never fails on a table that already holds rows), then the row fill, then {@code SetNotNull}.
     *
     * <p>The fill depends on its kind:
     * <ul>
     *   <li>{@link ChangeLogOperation.Fill.Constant}: a {@link SchemaOperation.BackfillColumn}, so the
     *       literal comes from {@link #renderLiteral} for the desired column's type;</li>
     *   <li>{@link ChangeLogOperation.Fill.RandomUuid} on a {@code STRING} column: the per-row value of
     *       {@link #externalIdBackfillDdl}, applied to an ordinary user column;</li>
     *   <li>{@link ChangeLogOperation.Fill.RandomUuid} on a {@code UUID} column: {@code uuidv7()} without
     *       the {@code ::text} cast, which a native {@code uuid} column would not accept
     *       ({@code DATABASE-POSTGRES-CHANGELOG-9}).</li>
     * </ul>
     * {@code SetNotNull} is added only when the desired column is {@code NOT NULL}; a nullable entry has
     * nothing to tighten and skips it.
     *
     * @param addColumn the entry to render; never {@code null}
     * @return the statements in execution order; never {@code null}
     * @throws KekropDatabaseException from {@link #renderLiteral} when a constant fill has no literal for
     *                                 the column's type or holds U+0000
     */
    private @NotNull List<@NotNull String> renderChangeLogAddColumn(
            @NotNull ChangeLogOperation.AddColumn addColumn) {
        AttributeMeta desired = addColumn.column();
        AttributeMeta nullableColumn =
                new AttributeMeta(
                        desired.name(),
                        desired.type(),
                        desired.length(),
                        desired.precision(),
                        desired.scale(),
                        false,
                        desired.referenceTable(),
                        desired.createdAtColumn(),
                        desired.updatedAtColumn(),
                        desired.externalIdColumn(),
                        desired.enumClass(),
                        desired.collation());
        List<String> statements =
                new ArrayList<>(
                        ddl(new SchemaOperation.AddColumn(addColumn.table(), nullableColumn)));
        statements.addAll(
                switch (addColumn.fill()) {
                    case ChangeLogOperation.Fill.Constant constant ->
                            ddl(
                                    new SchemaOperation.BackfillColumn(
                                            addColumn.table(), desired, constant.value()));
                    // A native uuid column takes uuidv7() as is (the text cast would not assign to
                    // it); the STRING
                    // path keeps the external-id rendering unchanged.
                    case ChangeLogOperation.Fill.RandomUuid ignored ->
                            desired.type() == ColumnType.UUID
                                    ? List.of(
                                            "UPDATE "
                                                    + addColumn.table()
                                                    + " SET "
                                                    + desired.name()
                                                    + " = uuidv7() WHERE "
                                                    + desired.name()
                                                    + " IS NULL")
                                    : externalIdBackfillDdl(addColumn.table(), desired);
                });
        if (desired.notNull()) {
            statements.addAll(
                    ddl(new SchemaOperation.SetNotNull(addColumn.table(), desired.name())));
        }
        return statements;
    }

    // ------------------------------------------------------------------------------------------------
    // introspect — pg_catalog exclusively, namespace = current_schema
    // ------------------------------------------------------------------------------------------------

    /** One physical table found in {@code current_schema()}, before any prefix filtering. */
    private record TableRef(long oid, @NotNull String name) {}

    /** One physical column of a table, as read from {@code pg_catalog}, before reverse type mapping. */
    private record ColumnRow(
            @NotNull String name,
            @NotNull String typeName,
            int typeModifier,
            boolean notNull,
            @NotNull String identity,
            @Nullable String collation) {}

    /**
     * One physical index of a table, before its column texts are resolved. {@code keyColumnCount} is
     * {@code indnkeyatts} (the key columns proper); {@code totalColumnCount} is {@code indnatts} (key
     * columns plus any {@code INCLUDE} columns) — {@code totalColumnCount > keyColumnCount} marks an
     * {@code INCLUDE}-carrying index. {@code accessMethod} is {@code pg_am.amname}
     * ({@code pg_class.relam} of the index's own {@code pg_class} row) — {@code "btree"} for a plain
     * index, anything else (e.g. {@code "hash"}, {@code "gist"}) marks a non-default access method.
     * {@code nullsNotDistinct} is {@code pg_index.indnullsnotdistinct} (PostgreSQL >= 15
     * only, widened) — always {@code false} on a server whose catalog lacks
     * the column, never a broken query (see {@link #supportsNullsNotDistinct}).
     */
    private record IndexRow(
            @NotNull String name,
            long oid,
            boolean unique,
            int keyColumnCount,
            int totalColumnCount,
            boolean hasPredicate,
            @Nullable String predicateText,
            @Nullable String comment,
            @NotNull String accessMethod,
            boolean nullsNotDistinct) {}

    /** One physical foreign-key constraint of a table, before its referenced table name is resolved. */
    private record ForeignKeyRow(@NotNull String name, long referencedTableOid) {}

    private static @NotNull List<@NotNull TableRef> listTables(@NotNull Connection connection)
            throws SQLException {
        String sql =
                "SELECT c.oid, c.relname FROM pg_catalog.pg_class c "
                        + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
                        + "WHERE c.relkind = 'r' AND n.nspname = current_schema()";
        List<TableRef> tables = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                tables.add(new TableRef(rs.getLong("oid"), rs.getString("relname")));
            }
        }
        return tables;
    }

    private static @NotNull ActualTable introspectTable(
            @NotNull Connection connection,
            @NotNull TableRef tableRef,
            @NotNull String tableNamePrefix,
            boolean nullsNotDistinctSupported)
            throws SQLException {
        List<AttributeMeta> attributes = new ArrayList<>();
        List<String> unmappableColumns = new ArrayList<>();
        ColumnRow idColumn = null;
        for (ColumnRow column : readColumns(connection, tableRef.oid())) {
            if (BindSlot.Id.COLUMN_NAME.equals(column.name())) {
                idColumn = column;
                continue;
            }
            AttributeMeta mapped = mapColumn(column);
            if (mapped == null) {
                unmappableColumns.add(column.name());
            } else {
                attributes.add(mapped);
            }
        }
        IdColumnState idState = judgeIdColumnState(connection, tableRef.oid(), idColumn);
        List<NamedIndex> indexes =
                readIndexes(connection, tableRef.oid(), nullsNotDistinctSupported);
        List<NamedForeignKey> foreignKeys =
                readForeignKeys(connection, tableRef.oid(), tableNamePrefix);
        String logicalName = stripPrefix(tableRef.name(), tableNamePrefix);
        TableMeta meta = new TableMeta(logicalName, SchemaMode.MANAGED, attributes, List.of());
        return new ActualTable(
                tableRef.name(), meta, idState, unmappableColumns, indexes, foreignKeys);
    }

    private static @NotNull List<@NotNull ColumnRow> readColumns(
            @NotNull Connection connection, long tableOid) throws SQLException {
        String sql =
                "SELECT a.attname, a.attnotnull, a.atttypmod, t.typname, a.attidentity, c.collname "
                        + "FROM pg_catalog.pg_attribute a "
                        + "JOIN pg_catalog.pg_type t ON t.oid = a.atttypid "
                        + "LEFT JOIN pg_catalog.pg_collation c ON c.oid = a.attcollation "
                        + "WHERE a.attrelid::bigint = ? AND a.attnum > 0 AND NOT a.attisdropped "
                        + "ORDER BY a.attnum";
        List<ColumnRow> columns = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, tableOid);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    columns.add(
                            new ColumnRow(
                                    rs.getString("attname"),
                                    rs.getString("typname"),
                                    rs.getInt("atttypmod"),
                                    rs.getBoolean("attnotnull"),
                                    rs.getString("attidentity"),
                                    rs.getString("collname")));
                }
            }
        }
        return columns;
    }

    /**
     * The reverse (physical → logical) type mapping — the strict inverse of {@link #physicalType}'s
     * table. {@code null} means "no logical mapping" — the caller reports the
     * column via {@link ActualTable#unmappableColumns()}, never guessed into a {@link ColumnType}.
     * Decode quirks: a {@code varchar}'s length is {@code atttypmod - 4}; an unbounded {@code varchar}
     * ({@code atttypmod == -1}) is unmappable. A {@code numeric}'s precision/scale are unpacked from its
     * own typmod encoding ({@code precision = ((typmod - 4) >> 16) & 0xFFFF}); {@code scale} is decoded
     * as a <b>signed</b> value from the low 11 bits ({@code scale = (((typmod - 4) & 0x7FF) ^ 1024) -
     * 1024}) — PostgreSQL >= 15 supports a negative scale (e.g. {@code numeric(5,-2)}), and an unsigned
     * mask would report it as large positive garbage instead. A bare (unparameterized) {@code numeric}
     * ({@code atttypmod == -1}) is unmappable. A
     * zone-less {@code timestamp} (PostgreSQL {@code typname} {@code "timestamp"}, as opposed to {@code
     * "timestamptz"}) is unmappable — it never round-trips to {@link ColumnType#TIMESTAMP}, which is
     * always a moment in time.
     */
    private static @Nullable AttributeMeta mapColumn(@NotNull ColumnRow column) {
        return switch (column.typeName()) {
            case "varchar" -> {
                if (column.typeModifier() == -1) {
                    yield null;
                }
                yield new AttributeMeta(
                        column.name(),
                        ColumnType.STRING,
                        column.typeModifier() - 4,
                        -1,
                        -1,
                        column.notNull(),
                        null,
                        null,
                        nonDefaultCollation(column));
            }
            case "text" ->
                    new AttributeMeta(
                            column.name(),
                            ColumnType.TEXT,
                            -1,
                            -1,
                            -1,
                            column.notNull(),
                            null,
                            null,
                            nonDefaultCollation(column));
            case "int4" ->
                    new AttributeMeta(
                            column.name(), ColumnType.INT, -1, -1, -1, column.notNull(), null);
            case "int8" ->
                    new AttributeMeta(
                            column.name(), ColumnType.LONG, -1, -1, -1, column.notNull(), null);
            case "bool" ->
                    new AttributeMeta(
                            column.name(), ColumnType.BOOL, -1, -1, -1, column.notNull(), null);
            case "numeric" -> {
                if (column.typeModifier() == -1) {
                    yield null;
                }
                int unpacked = column.typeModifier() - 4;
                int precision = (unpacked >> 16) & 0xFFFF;
                // PostgreSQL >= 15 encodes scale as a SIGNED value in the low 11 bits (to support a
                // negative scale, e.g. numeric(5,-2), legal since PG 15): sign-extend rather than
                // mask
                // unsigned, or a negative scale decodes as large positive garbage (2046 for scale
                // -2).
                int scale = ((unpacked & 0x7FF) ^ 1024) - 1024;
                yield new AttributeMeta(
                        column.name(),
                        ColumnType.DECIMAL,
                        -1,
                        precision,
                        scale,
                        column.notNull(),
                        null);
            }
            case "date" ->
                    new AttributeMeta(
                            column.name(), ColumnType.DATE, -1, -1, -1, column.notNull(), null);
            case "jsonb" ->
                    new AttributeMeta(
                            column.name(), ColumnType.JSONB, -1, -1, -1, column.notNull(), null);
            case "uuid" ->
                    new AttributeMeta(
                            column.name(), ColumnType.UUID, -1, -1, -1, column.notNull(), null);
            case "bytea" ->
                    new AttributeMeta(
                            column.name(), ColumnType.BYTES, -1, -1, -1, column.notNull(), null);
            case "timestamptz" ->
                    new AttributeMeta(
                            column.name(),
                            ColumnType.TIMESTAMP,
                            -1,
                            -1,
                            -1,
                            column.notNull(),
                            null);
            default -> null;
        };
    }

    /**
     * The column's actual collation name, or {@code null} for the database default ({@code pg_collation}
     * names it {@code default}): the reconciliation reads {@code null} as "the default" and only ever
     * compares a collation the model declares ({@code DATABASE-POSTGRES-COLLATION-2}).
     */
    private static @Nullable String nonDefaultCollation(@NotNull ColumnRow column) {
        return "default".equals(column.collation()) ? null : column.collation();
    }

    /**
     * {@link IdColumnState} judgment: {@code OK} is exactly a single-column
     * primary key named {@link BindSlot.Id#COLUMN_NAME}, {@code bigint}, identity {@code ALWAYS} ({@code
     * attidentity == 'a'}, never {@code 'd'} = {@code BY DEFAULT}). {@code idColumn == null} (no column
     * named {@code "id"} at all) is {@code MISSING}; every other shape (wrong type, not identity-{@code
     * ALWAYS}, not a primary key, or a composite primary key including {@code id}) is {@code MALFORMED}.
     */
    private static @NotNull IdColumnState judgeIdColumnState(
            @NotNull Connection connection, long tableOid, @Nullable ColumnRow idColumn)
            throws SQLException {
        if (idColumn == null) {
            return IdColumnState.MISSING;
        }
        if (!"int8".equals(idColumn.typeName()) || !"a".equals(idColumn.identity())) {
            return IdColumnState.MALFORMED;
        }
        List<String> primaryKeyColumns = readPrimaryKeyColumns(connection, tableOid);
        if (primaryKeyColumns.size() != 1 || !primaryKeyColumns.contains(BindSlot.Id.COLUMN_NAME)) {
            return IdColumnState.MALFORMED;
        }
        return IdColumnState.OK;
    }

    private static @NotNull List<@NotNull String> readPrimaryKeyColumns(
            @NotNull Connection connection, long tableOid) throws SQLException {
        String sql =
                "SELECT a.attname FROM pg_catalog.pg_constraint con "
                        + "JOIN pg_catalog.pg_attribute a ON a.attrelid = con.conrelid AND a.attnum = ANY(con.conkey) "
                        + "WHERE con.conrelid::bigint = ? AND con.contype = 'p'";
        List<String> columns = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, tableOid);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    columns.add(rs.getString("attname"));
                }
            }
        }
        return columns;
    }

    /**
     * Every non-constraint-backed index on the table. An index <em>owned by</em> a {@code pg_constraint} entry —
     * primary key, {@code
     * UNIQUE}, or {@code EXCLUDE} — is filtered out entirely via a {@code NOT EXISTS} against {@code
     * pg_constraint.conindid} restricted to {@code contype IN ('p', 'u', 'x')}, which also covers the primary key (no
     * standalone {@code NOT indisprimary} check is needed): the primary key's own backing index still belongs
     * exclusively to {@link IdColumnState}, never to {@link ActualTable#indexes()}, and a {@code
     * UNIQUE}/{@code EXCLUDE} constraint's backing index is foreign by definition — the framework never
     * creates constraints, so reporting it would produce an unexecutable {@code DROP INDEX} (PostgreSQL
     * requires {@code ALTER TABLE ... DROP CONSTRAINT} instead). The {@code contype} restriction is
     * load-bearing, not cosmetic: for {@code contype = 'f'} (foreign key), {@code conindid} names the
     * index on the <em>referenced</em> table that the foreign key merely uses — not one it owns — so an
     * unrestricted {@code NOT EXISTS} would also erase an ordinary index a foreign key from another
     * table happens to reference, which {@code introspect} would then never see again (a non-convergent
     * diff: {@code SchemaReconciler} replans the same {@code CreateIndex} on every {@code open(...)},
     * and {@code CREATE INDEX} fails "already exists" forever). {@code p}/{@code u}/{@code x} are the
     * only {@code contype} values whose {@code conindid} names their own backing index; the redundant
     * {@code con.conrelid = ix.indrelid} conjunct is true by construction for those three types and
     * lets the planner use {@code pg_constraint}'s {@code conrelid} index instead of a sequential scan.
     * Each column's text comes from {@code pg_get_indexdef}, which returns the plain column name for a
     * simple key column and the expression text for an expression key — the same call naturally makes an
     * expression-key index deliberately unmatchable, with no separate expression-detection branch
     * needed. {@code indnkeyatts} vs. {@code indnatts} distinguishes
     * an {@code INCLUDE}-carrying index — see {@link #readIndexColumnTexts}. The
     * per-position {@code pg_get_indexdef(oid, i, true)} call strips ordering/opclass/collation modifiers
     * entirely (it returns a bare column name regardless), so a non-btree access method, a per-column
     * ordering bit, a non-default operator class, and a non-default per-column collation are detected
     * separately from {@code pg_catalog} flags — never from that stripped text — and reported via a
     * trailing marker element added by {@link #applyPerColumnModifiers} plus the {@code accessMethod} /
     * {@code nullsNotDistinct} checks below, never by rewriting a key
     * column's own slot (see that method's javadoc for why).
     *
     * <p>A {@code gin} index the model can represent is reported as {@link IndexMethod#GIN} with its
     * operator class and carries neither the {@code USING(...)} nor the {@code OPCLASS(...)} marker. That
     * is either a {@code jsonb} index with {@code jsonb_ops} or {@code jsonb_path_ops}, or a {@code text} /
     * {@code varchar} index with {@code gin_trgm_ops}, one class throughout
     * ({@link #readModelledGinOperatorClass}; {@code DATABASE-POSTGRES-INTROSPECT-18},
     * {@code DATABASE-POSTGRES-INTROSPECT-19}). Any other {@code gin} index stays deliberately
     * unmatchable ({@code DATABASE-POSTGRES-UNMATCHABLE-5}).
     *
     * <p>{@code NULLS NOT DISTINCT} is a modelled property of a {@code btree} index
     * ({@code DATABASE-POSTGRES-INTROSPECT-12}); on any other access method the flag keeps the
     * {@code NULLS NOT DISTINCT} marker, so that index never matches a model index.
     *
     * @param connection                the connection to read the catalog through
     * @param tableOid                  the table's {@code pg_class} oid
     * @param nullsNotDistinctSupported whether the server's {@code pg_index} has {@code indnullsnotdistinct};
     *                                  when {@code false} the flag reads as {@code false} for every index
     * @return the table's reportable indexes, each with its actual physical name
     * @throws SQLException if a catalog query fails
     */
    private static @NotNull List<@NotNull NamedIndex> readIndexes(
            @NotNull Connection connection, long tableOid, boolean nullsNotDistinctSupported)
            throws SQLException {
        // indnullsnotdistinct exists only on PostgreSQL >= 15 (supportsNullsNotDistinct); on an
        // older
        // server the column literally does not exist, so selecting it unconditionally would fail
        // the
        // whole query — substitute a literal "false" instead of the (absent) catalog column.
        String nullsNotDistinctSelect =
                nullsNotDistinctSupported ? "ix.indnullsnotdistinct" : "false";
        String sql =
                "SELECT ic.relname AS index_name, ic.oid AS index_oid, ix.indisunique AS is_unique, "
                        + "ix.indnkeyatts AS key_col_count, ix.indnatts AS total_col_count, "
                        + "(ix.indpred IS NOT NULL) AS has_predicate, "
                        + "pg_get_expr(ix.indpred, ix.indrelid) AS pred_text, "
                        + "obj_description(ic.oid, 'pg_class') AS idx_comment, "
                        + "am.amname AS access_method, "
                        + nullsNotDistinctSelect
                        + " AS nulls_not_distinct "
                        + "FROM pg_catalog.pg_index ix "
                        + "JOIN pg_catalog.pg_class ic ON ic.oid = ix.indexrelid "
                        + "JOIN pg_catalog.pg_am am ON am.oid = ic.relam "
                        + "WHERE ix.indrelid::bigint = ? "
                        + "AND NOT EXISTS (SELECT 1 FROM pg_catalog.pg_constraint con WHERE con.conindid = ix.indexrelid "
                        + "AND con.contype IN ('p', 'u', 'x') AND con.conrelid = ix.indrelid)";
        List<IndexRow> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, tableOid);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    rows.add(
                            new IndexRow(
                                    rs.getString("index_name"),
                                    rs.getLong("index_oid"),
                                    rs.getBoolean("is_unique"),
                                    rs.getInt("key_col_count"),
                                    rs.getInt("total_col_count"),
                                    rs.getBoolean("has_predicate"),
                                    rs.getString("pred_text"),
                                    rs.getString("idx_comment"),
                                    rs.getString("access_method"),
                                    rs.getBoolean("nulls_not_distinct")));
                }
            }
        }
        List<NamedIndex> indexes = new ArrayList<>();
        for (IndexRow row : rows) {
            List<String> columns =
                    readIndexColumnTexts(
                            connection, row.oid(), row.keyColumnCount(), row.totalColumnCount());
            // A jsonb GIN index with one modelled operator class is fully representable: it carries
            // neither the USING marker nor the OPCLASS marker and reads back method + class.
            GinOperatorClass modelledGinClass =
                    "gin".equals(row.accessMethod())
                            ? readModelledGinOperatorClass(
                                    connection, row.oid(), row.keyColumnCount())
                            : null;
            applyPerColumnModifiers(connection, row.oid(), columns, modelledGinClass != null);
            if (!"btree".equals(row.accessMethod()) && modelledGinClass == null) {
                // Index-wide, unlike the per-column ordering/opclass/collation modifiers just above
                // —
                // folded in as its own trailing marker element, the same shape
                // the INCLUDE marker uses, so it survives regardless of how many key/INCLUDE
                // columns
                // precede it.
                columns.add("USING(" + row.accessMethod() + ")");
            }
            // A btree index carries the flag as a modelled property
            // (DATABASE-POSTGRES-INTROSPECT-12); only
            // a non-btree index with the flag stays unmatchable through the marker.
            boolean nullsNotDistinctFlag =
                    row.nullsNotDistinct() && "btree".equals(row.accessMethod());
            if (row.nullsNotDistinct() && !nullsNotDistinctFlag) {
                // Index-wide too (NULLS NOT DISTINCT applies to the whole unique index, not one
                // column),
                // same trailing-marker shape as USING(<amname>) just above — a boolean flag carries
                // no
                // parameter, so the marker is the bare keyword phrase itself.
                columns.add("NULLS NOT DISTINCT");
            }
            String where =
                    resolveIndexWhere(row.hasPredicate(), row.predicateText(), row.comment());
            IndexMeta definition =
                    modelledGinClass == null
                            ? new IndexMeta(
                                    columns,
                                    row.unique(),
                                    where,
                                    IndexMethod.BTREE,
                                    GinOperatorClass.JSONB_OPS,
                                    nullsNotDistinctFlag)
                            : new IndexMeta(
                                    columns,
                                    row.unique(),
                                    where,
                                    IndexMethod.GIN,
                                    modelledGinClass);
            indexes.add(new NamedIndex(row.name(), definition));
        }
        return indexes;
    }

    /**
     * The operator class of a {@code gin} index the model can represent
     * ({@code DATABASE-POSTGRES-INTROSPECT-18}, {@code DATABASE-POSTGRES-INTROSPECT-19}): every key
     * column uses the same class, and that class is one of
     * <ul>
     *   <li>{@code jsonb_ops} or {@code jsonb_path_ops}, a {@code pg_catalog} class over {@code jsonb}
     *       ({@link GinOperatorClass#JSONB_OPS}, {@link GinOperatorClass#JSONB_PATH_OPS});
     *   <li>{@code gin_trgm_ops} over a {@code text} or {@code varchar} key column
     *       ({@link GinOperatorClass#TRGM_OPS}).
     * </ul>
     * {@code indclass} is {@code indnkeyatts}-long, so the row count must equal {@code keyColumnCount}.
     *
     * @param connection     the connection to read the catalog through
     * @param indexOid       the index's {@code pg_class} oid
     * @param keyColumnCount the index's {@code indnkeyatts}
     * @return the common operator class, or {@code null} for any other {@code gin} index (another type or
     *         class, mixed classes, an expression key, a {@code gin_trgm_ops} key that is not
     *         {@code text}/{@code varchar}), which keeps its unmatchable markers
     * @throws SQLException if the catalog query fails
     */
    private static @Nullable GinOperatorClass readModelledGinOperatorClass(
            @NotNull Connection connection, long indexOid, int keyColumnCount) throws SQLException {
        // The jsonb classes are pg_catalog classes over jsonb; gin_trgm_ops lives in the schema the
        // extension was installed into, so it is recognised by name and operand type (text) and
        // only when
        // the key column itself is text or varchar (DATABASE-POSTGRES-INTROSPECT-19). An expression
        // key has
        // no pg_attribute row (indkey = 0), so it is never modelled.
        String sql =
                "SELECT oc.opcname AS opclass_name, "
                        + "((oc.opcintype = 'pg_catalog.jsonb'::regtype AND ns.nspname = 'pg_catalog') "
                        + "OR (oc.opcname = 'gin_trgm_ops' AND oc.opcintype = 'pg_catalog.text'::regtype "
                        + "AND a.atttypid IN ('pg_catalog.text'::regtype, 'pg_catalog.varchar'::regtype))) AS modelled "
                        + "FROM pg_catalog.pg_index ix "
                        + "CROSS JOIN LATERAL unnest(ix.indclass) WITH ORDINALITY AS c(opclass, ord) "
                        + "JOIN pg_catalog.pg_opclass oc ON oc.oid = c.opclass "
                        + "JOIN pg_catalog.pg_namespace ns ON ns.oid = oc.opcnamespace "
                        + "LEFT JOIN pg_catalog.pg_attribute a ON a.attrelid = ix.indrelid "
                        + "AND a.attnum = ix.indkey[(c.ord - 1)::int] "
                        + "WHERE ix.indexrelid::bigint = ?";
        String commonName = null;
        int rows = 0;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, indexOid);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    rows++;
                    String name = rs.getString("opclass_name");
                    if (!rs.getBoolean("modelled")
                            || (commonName != null && !commonName.equals(name))) {
                        return null;
                    }
                    commonName = name;
                }
            }
        }
        if (rows != keyColumnCount || commonName == null) {
            return null;
        }
        return switch (commonName) {
            case "jsonb_ops" -> GinOperatorClass.JSONB_OPS;
            case "jsonb_path_ops" -> GinOperatorClass.JSONB_PATH_OPS;
            case "gin_trgm_ops" -> GinOperatorClass.TRGM_OPS;
            default -> null;
        };
    }

    /**
     * {@code true} iff the connected server's {@code pg_index} catalog carries the {@code
     * indnullsnotdistinct} column (PostgreSQL >= 15 only, widened). Read
     * defensively via {@code pg_attribute} — a plain catalog-attribute existence check, not a server
     * version comparison — so the same code path is correct regardless of how the JDBC driver itself
     * reports the server version. A pre-15 server has no such column at all: selecting it unconditionally
     * in {@link #readIndexes} would fail the whole introspection pass on every table, so that method
     * substitutes a literal {@code false} in its place instead of reading the (absent) column, so the
     * flag defaults to {@code false} when the catalog lacks it.
     *
     * @param connection the connection to read the catalog through
     * @return whether {@code pg_index} has the {@code indnullsnotdistinct} column
     * @throws SQLException if the catalog query fails
     */
    private static boolean supportsNullsNotDistinct(@NotNull Connection connection)
            throws SQLException {
        String sql =
                "SELECT 1 FROM pg_catalog.pg_attribute "
                        + "WHERE attrelid = 'pg_catalog.pg_index'::regclass "
                        + "AND attname = 'indnullsnotdistinct' AND NOT attisdropped";
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            return rs.next();
        }
    }

    /**
     * Detects per-key-column ordering/opclass/collation modifiers the model cannot represent:
     * a non-default {@code indoption} bit ({@code DESC}, {@code NULLS FIRST}), a
     * non-default operator class ({@code pg_opclass.opcdefault = false} for the chosen {@code indclass}
     * entry — directly the catalog's own "is this the type's default opclass" flag, so no separate
     * default-opclass lookup is needed), or a non-default per-column collation ({@code
     * pg_index.indcollation} differing from the underlying column's own effective collation, {@code
     * pg_attribute.attcollation} — comparing the two oids directly already encodes "differs from the
     * column's own/default collation": a non-collatable column and an unset {@code indcollation} entry are
     * both {@code 0}, so no mismatch is ever flagged for them). {@code indoption}/{@code indclass}/{@code
     * indcollation} are {@code indnkeyatts}-long by construction (unlike {@code indkey}, none of them ever
     * include {@code INCLUDE} columns), so they line up 1:1 with {@code columns}' leading {@code
     * keyColumnCount} entries with no extra bounds parameter. {@code indkey} is joined in only to resolve
     * each key column's own {@code attcollation} for that comparison — an expression key column has no
     * backing {@code pg_attribute} row (its {@code indkey} entry is {@code 0}, and attribute numbering
     * starts at {@code 1}), so the join simply misses and the column's own collation reads as {@code 0};
     * that under-informed case still returns a safe answer (a set {@code indcollation} on an expression
     * key is reported as a mismatch, joining the family of markers an expression key already carries via
     * never a silent miss).
     *
     * <p>An offending position's own slot is left untouched — the plain column/expression text {@link
     * #readIndexColumnTexts} put there is never rewritten. Instead {@code columns} gets one new trailing
     * marker element per offending position, {@code MODIFIERS(<position>:<modifiers>)} (0-based {@code
     * position}, modifiers space-joined) — the same shape the {@code INCLUDE} marker uses and
     * the access method already uses ({@code USING(<amname>)}). The slot is not rewritten in place
     * ({@code columns.set(position, ... + " " + modifiers)}) because that would break {@code SchemaReconciler}'s A3
     * exclusion — {@code
     * excludeTouchingDroppedColumns}/{@code touchesAnyDroppedColumn} compare each {@code columns}
     * element <em>whole</em> against a dropped column's bare name, so a rewritten slot (e.g. {@code "email
     * DESC"}) no longer equals {@code "email"}, the index would stop being excluded once {@code email} was
     * dropped, and the diff would never converge. Leaving the slot
     * bare keeps it exactly what A3 needs to match, while the added trailing marker still makes the whole
     * definition unmatchable against any model-produced index — joining the family
     * (expression-key index, multi-column foreign key, {@code INCLUDE} marker).
     *
     * @param connection       the connection to read the catalog through
     * @param indexOid         the index's {@code pg_class} oid
     * @param columns          the index's column texts; receives the marker elements, appended in place
     * @param modelledGinClass {@code true} for a {@code gin} index whose operator class the model
     *                         represents (see {@link #readModelledGinOperatorClass}): its non-default class,
     *                         {@code jsonb_path_ops} over {@code jsonb} or {@code gin_trgm_ops} over
     *                         {@code text}/{@code varchar}, is then not reported as an {@code OPCLASS(...)}
     *                         modifier ({@code DATABASE-POSTGRES-UNMATCHABLE-9})
     * @throws SQLException if the catalog query fails
     */
    private static void applyPerColumnModifiers(
            @NotNull Connection connection,
            long indexOid,
            @NotNull List<String> columns,
            boolean modelledGinClass)
            throws SQLException {
        String sql =
                "SELECT o.ord AS ord, o.opt AS opt, oc.opcname AS opclass_name, "
                        + "oc.opcdefault AS opclass_default, "
                        + "col.collation_oid AS index_collation_oid, coll.collname AS index_collation_name, "
                        + "COALESCE(a.attcollation, 0) AS column_collation_oid "
                        + "FROM pg_catalog.pg_index ix "
                        + "CROSS JOIN LATERAL unnest(ix.indoption) WITH ORDINALITY AS o(opt, ord) "
                        + "JOIN LATERAL unnest(ix.indclass) WITH ORDINALITY AS c(opclass, ord2) ON c.ord2 = o.ord "
                        + "JOIN pg_catalog.pg_opclass oc ON oc.oid = c.opclass "
                        + "JOIN LATERAL unnest(ix.indcollation) WITH ORDINALITY AS col(collation_oid, ord3) "
                        + "ON col.ord3 = o.ord "
                        + "LEFT JOIN pg_catalog.pg_collation coll ON coll.oid = col.collation_oid "
                        + "LEFT JOIN LATERAL unnest(ix.indkey) WITH ORDINALITY AS k(attnum, ord4) ON k.ord4 = o.ord "
                        + "LEFT JOIN pg_catalog.pg_attribute a ON a.attrelid = ix.indrelid AND a.attnum = k.attnum "
                        + "WHERE ix.indexrelid::bigint = ? "
                        + "ORDER BY o.ord";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, indexOid);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    int position = rs.getInt("ord") - 1;
                    int options = rs.getInt("opt");
                    // INDOPTION_DESC = 0x0001, INDOPTION_NULLS_FIRST = 0x0002 (PostgreSQL's own
                    // pg_index
                    // bit layout) — either bit set is a per-column ordering the neutral model
                    // (plain
                    // ascending columns only) cannot express.
                    boolean descending = (options & 0x0001) != 0;
                    boolean nullsFirst = (options & 0x0002) != 0;
                    boolean opclassDefault = rs.getBoolean("opclass_default");
                    // oid is unsigned 32-bit in PostgreSQL; pgjdbc surfaces it as long and throws
                    // PSQLException on rs.getInt for a value past Integer.MAX_VALUE — reachable for
                    // a
                    // user-created collation's oid in a long-lived database. Match this file's own
                    // convention (every other oid column here is read via getLong).
                    long indexCollationOid = rs.getLong("index_collation_oid");
                    long columnCollationOid = rs.getLong("column_collation_oid");
                    // A zero indcollation entry means "not collatable" (the type has no notion of
                    // collation, e.g. integers) — only a non-zero entry differing from the key
                    // column's
                    // own effective collation is a modifier the neutral model cannot express.
                    boolean collationMismatch =
                            indexCollationOid != 0 && indexCollationOid != columnCollationOid;
                    List<String> modifiers = new ArrayList<>();
                    if (collationMismatch) {
                        modifiers.add("COLLATE(" + rs.getString("index_collation_name") + ")");
                    }
                    // jsonb_path_ops on a GIN index the model can represent is a modelled class,
                    // not a
                    // modifier (DATABASE-POSTGRES-UNMATCHABLE-9).
                    if (!opclassDefault && !modelledGinClass) {
                        modifiers.add("OPCLASS(" + rs.getString("opclass_name") + ")");
                    }
                    if (descending) {
                        modifiers.add("DESC");
                    }
                    if (nullsFirst) {
                        modifiers.add("NULLS FIRST");
                    }
                    if (!modifiers.isEmpty()) {
                        // Leave the key-column slot bare (SchemaReconciler's A3 exclusion needs it
                        // to stay
                        // an exact match against the dropped column's own name) and fold the
                        // modifiers
                        // into their own trailing marker element instead — see this method's
                        // javadoc.
                        columns.add(
                                "MODIFIERS(" + position + ":" + String.join(" ", modifiers) + ")");
                    }
                }
            }
        }
    }

    /**
     * Reads {@code keyColumnCount} key-column texts via {@code pg_get_indexdef}, plus, when {@code
     * totalColumnCount > keyColumnCount}, the trailing {@code INCLUDE} columns. The
     * key columns are read via {@code indnkeyatts}, never {@code indnatts} — so a covering index like
     * {@code (a) INCLUDE (b)} reads its key columns as exactly {@code (a)}, never {@code (a, b)}, which
     * would otherwise falsely match a model composite index on {@code (a, b)}. When {@code INCLUDE}
     * columns are present, the index is unrepresentable in the neutral model (it has no {@code INCLUDE}
     * concept at all): the include columns are folded into one trailing marker element (never plain
     * list entries) so the whole definition is deliberately unmatchable against any legitimately
     * buildable model index — joining the family (expression-key index, multi-column
     * foreign key) — and the exact-match reconciliation policy drops it once.
     */
    private static @NotNull List<@NotNull String> readIndexColumnTexts(
            @NotNull Connection connection, long indexOid, int keyColumnCount, int totalColumnCount)
            throws SQLException {
        String sql =
                "SELECT pg_get_indexdef(ix.indexrelid, gs.i, true) AS col_text "
                        + "FROM pg_catalog.pg_index ix, generate_series(1, ?) AS gs(i) "
                        + "WHERE ix.indexrelid::bigint = ? "
                        + "ORDER BY gs.i";
        List<String> columns = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, totalColumnCount);
            statement.setLong(2, indexOid);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    columns.add(rs.getString("col_text"));
                }
            }
        }
        if (totalColumnCount == keyColumnCount) {
            return columns;
        }
        List<String> keyColumns = columns.subList(0, keyColumnCount);
        List<String> includeColumns = columns.subList(keyColumnCount, totalColumnCount);
        List<String> result = new ArrayList<>(keyColumns);
        result.add("INCLUDE(" + String.join(", ", includeColumns) + ")");
        return result;
    }

    /**
     * The read-back {@code where} text: {@code ""} when the index has no
     * predicate at all (comments on a plain index are ignored entirely — {@code hasPredicate} is
     * checked first, before {@code comment}); the {@code COMMENT ON INDEX} text when both a predicate
     * and a comment are present (the round-trip path for an index this dialect's own {@link #ddl}
     * rendered); the {@code pg_get_expr}-normalized predicate text when a predicate exists without a
     * comment (a "foreign" index this dialect did not create — the honest mismatch self-heals in one
     * recreate, after which the comment exists and the diff converges).
     */
    private static @NotNull String resolveIndexWhere(
            boolean hasPredicate, @Nullable String predicateText, @Nullable String comment) {
        if (!hasPredicate) {
            return "";
        }
        if (comment != null) {
            return comment;
        }
        return predicateText == null ? "" : predicateText;
    }

    /**
     * Every foreign-key constraint on the table. A single-column reference
     * round-trips to ({@code column}, {@code referencedTable}); a multi-column foreign key — which
     * {@link NamedForeignKey#column()} structurally cannot represent (a single {@link String}) — joins
     * every referencing column name with {@code ,} into that one slot, deliberately unmatchable against
     * any legitimately-buildable single-column reference.
     */
    private static @NotNull List<@NotNull NamedForeignKey> readForeignKeys(
            @NotNull Connection connection, long tableOid, @NotNull String tableNamePrefix)
            throws SQLException {
        String sql =
                "SELECT con.conname AS name, con.confrelid AS confrelid "
                        + "FROM pg_catalog.pg_constraint con "
                        + "WHERE con.conrelid::bigint = ? AND con.contype = 'f'";
        List<ForeignKeyRow> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, tableOid);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    rows.add(new ForeignKeyRow(rs.getString("name"), rs.getLong("confrelid")));
                }
            }
        }
        List<NamedForeignKey> foreignKeys = new ArrayList<>();
        for (ForeignKeyRow row : rows) {
            List<String> referencingColumns =
                    readForeignKeyColumns(connection, tableOid, row.name());
            String referencedPhysicalName = readTableName(connection, row.referencedTableOid());
            String column =
                    referencingColumns.size() == 1
                            ? referencingColumns.getFirst()
                            : String.join(",", referencingColumns);
            String referencedTable = stripPrefix(referencedPhysicalName, tableNamePrefix);
            foreignKeys.add(new NamedForeignKey(row.name(), column, referencedTable));
        }
        return foreignKeys;
    }

    private static @NotNull List<@NotNull String> readForeignKeyColumns(
            @NotNull Connection connection, long tableOid, @NotNull String constraintName)
            throws SQLException {
        String sql =
                "SELECT a.attname AS col_name "
                        + "FROM pg_catalog.pg_constraint con "
                        + "CROSS JOIN LATERAL unnest(con.conkey) WITH ORDINALITY AS k(attnum, ord) "
                        + "JOIN pg_catalog.pg_attribute a ON a.attrelid = con.conrelid AND a.attnum = k.attnum "
                        + "WHERE con.conrelid::bigint = ? AND con.conname = ? "
                        + "ORDER BY k.ord";
        List<String> columns = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, tableOid);
            statement.setString(2, constraintName);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    columns.add(rs.getString("col_name"));
                }
            }
        }
        return columns;
    }

    private static @NotNull String readTableName(@NotNull Connection connection, long tableOid)
            throws SQLException {
        String sql = "SELECT relname FROM pg_catalog.pg_class WHERE oid::bigint = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, tableOid);
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("relname");
                }
            }
        }
        // pg_constraint.confrelid is a foreign-key reference into pg_class enforced by PostgreSQL
        // itself
        // (a dangling confrelid cannot exist while the constraint does) — this is a defensive
        // contract
        // check, not a reachable path, mirroring renderAddForeignKey's own null-referenceTable
        // guard.
        throw new KekropDatabaseException(
                "No pg_catalog.pg_class row found for oid "
                        + tableOid
                        + " while introspecting a foreign "
                        + "key's referenced table — this violates PostgreSQL's own referential integrity.");
    }

    /**
     * Strips {@code prefix} from {@code physicalName} if present, yielding the logical name. The
     * presence check is case-insensitive ({@code regionMatches(true, ...)}; see
     * {@link #introspect}), but the returned logical name keeps {@code physicalName}'s own casing (A2
     * requires no normalization of what {@code introspect} itself reports).
     */
    private static @NotNull String stripPrefix(
            @NotNull String physicalName, @NotNull String prefix) {
        return physicalName.regionMatches(true, 0, prefix, 0, prefix.length())
                ? physicalName.substring(prefix.length())
                : physicalName;
    }

    /**
     * {@code CREATE TABLE <table> (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, ...)}:
     * {@code ALWAYS}, not {@code BY DEFAULT} — the application never supplies ids, so the
     * database enforces it. Indexes/foreign keys are never embedded here (mirroring
     * {@link SchemaOperation.CreateTable}'s own contract that {@code table.indexes} is always empty).
     */
    private static @NotNull String renderCreateTable(
            @NotNull SchemaOperation.CreateTable createTable) {
        TableMeta table = createTable.table();
        List<String> columnDefs = new ArrayList<>();
        columnDefs.add(
                BindSlot.Id.COLUMN_NAME + " bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY");
        for (AttributeMeta attribute : table.attributes()) {
            columnDefs.add(columnDefinition(attribute));
        }
        return "CREATE TABLE " + table.name() + " (" + String.join(", ", columnDefs) + ")";
    }

    /**
     * Renders a {@link SchemaOperation.CreateIndex} into one or two statements. A plain index (no
     * {@code where}) is one {@code CREATE INDEX} statement. A {@code where}-carrying index adds a second
     * {@code COMMENT ON INDEX} statement carrying the authored {@code where} text verbatim: PostgreSQL
     * normalizes a stored predicate on read-back, so the authored text never round-trips through
     * {@code indpred} alone — the comment is what {@link #resolveIndexWhere} prefers on introspection
     * whenever both are present.
     *
     * @param createIndex the operation to render
     * @return the {@code CREATE INDEX} statement, followed by the {@code COMMENT ON INDEX} statement when
     *         the index has a {@code where} predicate; never empty
     */
    private static @NotNull List<@NotNull String> renderCreateIndexStatements(
            @NotNull SchemaOperation.CreateIndex createIndex) {
        IndexMeta index = createIndex.index();
        String name = indexName(createIndex.table(), index);
        String createSql = renderCreateIndex(createIndex, name);
        if (index.where().isEmpty()) {
            return List.of(createSql);
        }
        String commentSql =
                "COMMENT ON INDEX " + name + " IS '" + escapeSqlStringLiteral(index.where()) + "'";
        return List.of(createSql, commentSql);
    }

    /**
     * Renders the {@code CREATE [UNIQUE] INDEX} statement. A {@link IndexMethod#GIN} index renders
     * {@code USING gin (...)}, with {@code jsonb_path_ops} or {@code gin_trgm_ops} after every column when
     * that class is chosen (the class is per key column) and no explicit class for the default
     * {@code jsonb_ops} ({@code DATABASE-POSTGRES-DDL-23}). A {@link IndexMethod#BTREE} index renders no
     * {@code USING} clause and, when {@code nullsNotDistinct} is set, {@code NULLS NOT DISTINCT} after the
     * column list ({@code DATABASE-POSTGRES-DDL-13}). A {@code GIN}
     * index never renders the flag: the handler refuses that combination at build time
     * ({@code DATABASE-HANDLER-INDEXES-15}).
     *
     * @param createIndex the operation to render
     * @param name        the physical index name, from {@link #indexName}
     * @return the one statement; the {@code where} comment, when any, is a separate statement
     */
    private static @NotNull String renderCreateIndex(
            @NotNull SchemaOperation.CreateIndex createIndex, @NotNull String name) {
        IndexMeta index = createIndex.index();
        StringBuilder sql = new StringBuilder("CREATE ");
        if (index.unique()) {
            sql.append("UNIQUE ");
        }
        sql.append("INDEX ").append(name).append(" ON ").append(createIndex.table());
        if (index.method() == IndexMethod.GIN) {
            // jsonb_ops is the default class and renders no explicit operator class; jsonb_path_ops
            // and
            // gin_trgm_ops follow every column, since the class is per key column.
            String suffix =
                    index.operatorClass() == GinOperatorClass.JSONB_OPS
                            ? ""
                            : " " + postgresOperatorClass(index.operatorClass());
            List<String> columns = new ArrayList<>();
            for (String column : index.columns()) {
                columns.add(column + suffix);
            }
            sql.append(" USING gin (").append(String.join(", ", columns)).append(")");
        } else {
            sql.append(" (").append(String.join(", ", index.columns())).append(")");
            if (index.nullsNotDistinct()) {
                sql.append(" NULLS NOT DISTINCT");
            }
        }
        if (!index.where().isEmpty()) {
            sql.append(" WHERE ").append(index.where());
        }
        return sql.toString();
    }

    /**
     * The operator class as PostgreSQL spells it: {@code jsonb_ops}, {@code jsonb_path_ops} or
     * {@code gin_trgm_ops}. Shared by the DDL rendering and the index fingerprint, so the two cannot drift.
     *
     * @param operatorClass the modelled operator class
     * @return PostgreSQL's name for it
     */
    private static @NotNull String postgresOperatorClass(@NotNull GinOperatorClass operatorClass) {
        return switch (operatorClass) {
            case JSONB_OPS -> "jsonb_ops";
            case JSONB_PATH_OPS -> "jsonb_path_ops";
            case TRGM_OPS -> "gin_trgm_ops";
        };
    }

    /** Escapes {@code text} for embedding as a single-quoted SQL string literal (doubles each {@code '}). */
    private static @NotNull String escapeSqlStringLiteral(@NotNull String text) {
        return text.replace("'", "''");
    }

    /**
     * {@code ALTER TABLE <table> ADD CONSTRAINT <name> FOREIGN KEY (<column>) REFERENCES <referenceTable>
     * (id)}. {@link AttributeMeta#referenceTable()} carries the already-prefixed **physical** table name
     * here: core rewrites it from the logical name before building this operation
     * ({@code SchemaReconciler#withPhysicalReferenceTable}) — this method renders it as given; it never
     * applies a prefix itself, since it receives none.
     *
     * @throws KekropDatabaseException if the column carries no {@code referenceTable()} — a violated
     *                                 {@code SchemaOperation.AddForeignKey} contract, since the reconciler
     *                                 builds this operation only for an attribute that has one; the message
     *                                 names the column and the table, and the check fails fast instead of
     *                                 rendering {@code REFERENCES null} ({@code DATABASE-POSTGRES-DDL-16})
     */
    private static @NotNull String renderAddForeignKey(
            @NotNull SchemaOperation.AddForeignKey addForeignKey) {
        AttributeMeta column = addForeignKey.column();
        String referencedTable = column.referenceTable();
        if (referencedTable == null) {
            // SchemaOperation.AddForeignKey's own contract guarantees a non-null referenceTable()
            // here
            // (the reconciler only ever builds this operation from an attribute it already filtered
            // on
            // referenceTable() != null) — this is a defensive contract check, not a reachable path.
            throw new KekropDatabaseException(
                    "AddForeignKey.column().referenceTable() was null for column '"
                            + column.name()
                            + "' on table '"
                            + addForeignKey.table()
                            + "' — this violates the "
                            + "SchemaOperation.AddForeignKey contract.");
        }
        String constraintName = foreignKeyName(addForeignKey.table(), column.name());
        return "ALTER TABLE "
                + addForeignKey.table()
                + " ADD CONSTRAINT "
                + constraintName
                + " FOREIGN KEY ("
                + column.name()
                + ") REFERENCES "
                + referencedTable
                + " ("
                + BindSlot.Id.COLUMN_NAME
                + ")";
    }

    /**
     * {@code  COLLATE "<name>"} for a column with a declared collation, empty otherwise. The name is
     * always quoted as an identifier, a double quote inside it doubled, and never spliced unquoted
     * ({@code DATABASE-POSTGRES-COLLATION-1}).
     */
    private static @NotNull String collateClause(@NotNull AttributeMeta attribute) {
        String collation = attribute.collation();
        return collation == null ? "" : " COLLATE \"" + collation.replace("\"", "\"\"") + "\"";
    }

    /**
     * {@code <column> <physical-type> [COLLATE "<name>"] [NOT NULL]} for one column.
     */
    private static @NotNull String columnDefinition(@NotNull AttributeMeta attribute) {
        String definition =
                attribute.name() + " " + physicalType(attribute) + collateClause(attribute);
        return attribute.notNull() ? definition + " NOT NULL" : definition;
    }

    /**
     * Renders {@code value} as a SQL literal for {@code column}'s logical type. It is the single place
     * that turns a seed value into literal text, for both {@link SchemaOperation.BackfillColumn} and the
     * change-log {@link ChangeLogOperation.Fill.Constant} (the latter reaches it through
     * {@code BackfillColumn}).
     *
     * <p>Rendering per type ({@code DATABASE-POSTGRES-DDL-11}):
     * <ul>
     *   <li>{@code INT}, {@code LONG}: a bare decimal number, taken from {@code Number.intValue()} /
     *       {@code Number.longValue()}.</li>
     *   <li>{@code BOOL}: {@code TRUE} or {@code FALSE}.</li>
     *   <li>{@code STRING}, {@code TEXT}: an escape-string literal {@code E'...'} with every {@code \}
     *       doubled first and every {@code '} doubled after. Why {@code E'...'}: the server then reads the
     *       text identically whatever {@code standard_conforming_strings} is, and the DDL channel is plain
     *       SQL text, so the value must never be able to break out of the literal.</li>
     *   <li>{@code UUID}: {@code '<canonical form>'::uuid}.</li>
     * </ul>
     * Every other type is refused rather than guessed, because a guessed quoting rule would be an
     * injection surface ({@code DATABASE-POSTGRES-DDL-12}). The Java type of {@code value} is not checked
     * here: {@code BackfillColumn}'s constructor has already rejected a value the column does not accept,
     * so the casts below hold for every value that reaches this method.
     *
     * @param column the column the literal is for; only its {@code type()} and {@code name()} are read
     * @param value  the seed value, in the Java type {@code column.type()} accepts; never {@code null}
     * @return the literal text, ready to embed in an {@code UPDATE ... SET} statement
     * @throws KekropDatabaseException if a {@code STRING}/{@code TEXT} value contains U+0000, which a
     *                                 PostgreSQL text value cannot hold ({@code DATABASE-POSTGRES-DDL-25});
     *                                 or if the type is {@code DECIMAL}, {@code DATE}, {@code TIMESTAMP},
     *                                 {@code ENUM}, {@code JSONB} or {@code BYTES}, which have no literal
     *                                 rendering ({@code DATABASE-POSTGRES-DDL-26}); both messages name the
     *                                 column
     */
    private static @NotNull String renderLiteral(
            @NotNull AttributeMeta column, @NotNull Object value) {
        return switch (column.type()) {
            case INT -> String.valueOf(((Number) value).intValue());
            case LONG -> String.valueOf(((Number) value).longValue());
            case BOOL -> ((Boolean) value) ? "TRUE" : "FALSE";
            case STRING, TEXT -> {
                String text = (String) value;
                // PostgreSQL text/varchar cannot hold U+0000; refuse here, before any statement
                // runs.
                if (text.indexOf('\0') >= 0) {
                    throw new KekropDatabaseException(
                            "BackfillColumn value for column '"
                                    + column.name()
                                    + "' (ColumnType."
                                    + column.type()
                                    + ") contains a NUL character, which a PostgreSQL text value cannot hold.");
                }
                // Escape-string form with every backslash doubled first, then every quote doubled:
                // the
                // server reads it identically whatever standard_conforming_strings is set to.
                yield "E'" + escapeSqlStringLiteral(text.replace("\\", "\\\\")) + "'";
            }
            case UUID -> "'" + value + "'::uuid";
            case DECIMAL, DATE, TIMESTAMP, ENUM, JSONB, BYTES ->
                    throw new KekropDatabaseException(
                            "BackfillColumn literal rendering is not implemented for ColumnType."
                                    + column.type()
                                    + " (column '"
                                    + column.name()
                                    + "') — only INT, LONG, BOOL, STRING, TEXT and "
                                    + "UUID are implemented; add a deliberate branch here when a real caller "
                                    + "needs another type, rather than guessing at its quoting rules.");
        };
    }

    /**
     * The physical PostgreSQL type for one logical {@link org.kekrop.database.ColumnType}:
     * {@code STRING → varchar(length)}, {@code TEXT → text}, {@code INT → integer}, {@code
     * LONG → bigint}, {@code BOOL → boolean}, {@code DECIMAL → numeric(precision, scale)}, {@code DATE →
     * date}, {@code TIMESTAMP → timestamptz} (a moment in time, {@link java.time.Instant} — {@code
     * timestamp} would silently drop the zone, the documented trap), {@code ENUM → varchar(length)}
     * — byte-for-byte what {@code STRING} renders ({@code DATABASE-POSTGRES-TYPES-3}), {@code JSONB →
     * jsonb} (never the text-preserving {@code json} type; {@code DATABASE-POSTGRES-TYPES-1}), {@code UUID →
     * uuid} (the native type, never a {@code varchar} holding UUID text). {@link
     * #mapColumn} is therefore deliberately NOT taught an inverse {@code varchar → ENUM} mapping
     * ({@code DATABASE-POSTGRES-INTROSPECT-10}); reconciling an {@code ENUM}-desired column against the
     * {@code STRING}-introspected actual one is {@code kekrop-database-core}'s {@code SchemaReconciler}
     * job, not this dialect's.
     */
    private static @NotNull String physicalType(@NotNull AttributeMeta attribute) {
        return switch (attribute.type()) {
            case STRING, ENUM -> "varchar(" + attribute.length() + ")";
            case TEXT -> "text";
            case INT -> "integer";
            case LONG -> "bigint";
            case BOOL -> "boolean";
            case DECIMAL -> "numeric(" + attribute.precision() + ", " + attribute.scale() + ")";
            case DATE -> "date";
            case TIMESTAMP -> "timestamptz";
            case JSONB -> "jsonb";
            case UUID -> "uuid";
            // bytea has no length: a declared BYTES size limit renders no DDL (DATABASE-TYPE-22).
            case BYTES -> "bytea";
        };
    }

    /**
     * The deterministic physical index name: {@code <table>_ix_<col1>_<col2>...},
     * plus {@code _u} when unique. The readable form is used only when it is provably unambiguous and
     * fits the limit; otherwise the readable tail is replaced by an 8-hex fingerprint of the full
     * definition, with the {@code table} part itself truncated (never mid-character) so the whole result
     * always stays within PostgreSQL's {@value #MAX_IDENTIFIER_LENGTH}-byte identifier limit —
     * determinism and uniqueness beat readability in that corner:
     * <ul>
     *   <li>the index method is {@link IndexMethod#GIN}: the readable form carries neither the method nor
     *       the operator class, so a GIN index would collide with a BTREE (or other-class GIN) index over
     *       the same columns ({@code DATABASE-POSTGRES-NAMING-13});</li>
     *   <li>the index carries the {@code nullsNotDistinct} flag: the readable form carries no flag, so it
     *       would collide with the plain unique index over the same columns
     *       ({@code DATABASE-POSTGRES-NAMING-14});</li>
     *   <li>the index carries a {@code where} predicate (unrenderable inside a readable name);</li>
     *   <li>{@code table} itself contains the {@code _ix_} join token — the same token the readable form
     *       inserts between {@code table} and the joined columns, so a table name that already embeds it
     *       makes the split point ambiguous (e.g. {@code indexName("a_ix_b", ("c"))} and {@code
     *       indexName("a", ("b", "ix", "c"))} would otherwise both render {@code a_ix_b_ix_c}). This guard
     *       is independent of the column-content guard below: it inspects {@code table}, which the column
     *       checks never touch;</li>
     *   <li>any column name contains {@code _} — the join separator itself, which makes the joined
     *       string ambiguous (e.g. index {@code ("user_name")} and index {@code ("user", "name")} would
     *       otherwise both render {@code <table>_ix_user_name}). When no column name contains {@code _},
     *       the {@code _}-joined form is unambiguous: with a separator that never occurs inside an
     *       element, the split point is unique in reverse, so no other column list maps to the same
     *       string;</li>
     *   <li>any column name literally equals {@code "u"} — the {@code _u} uniqueness suffix appended
     *       after the join is itself just another {@code _}-separated token, so it is indistinguishable
     *       from a trailing column named {@code u}: unique {@code ("a")} and non-unique {@code ("a",
     *       "u")} would otherwise both render {@code <table>_ix_a_u}. The check applies to every index
     *       regardless of its own {@code unique} flag, since the colliding partner's shape (unique vs.
     *       non-unique, and which side holds the trailing {@code u}) is not known locally — forcing the
     *       fingerprint whenever a {@code u} column is present, on either side, means no readable name is
     *       ever produced for a definition that could be the collision partner, which closes the channel
     *       completely;</li>
     *   <li>the readable name's UTF-8 byte length would exceed the limit.</li>
     * </ul>
     *
     * @param table the physical table name
     * @param index the index definition; its method, operator class and {@code nullsNotDistinct} flag take
     *              part in the name only through the fingerprint
     * @return the name, at most {@value #MAX_IDENTIFIER_LENGTH} bytes long, the same for equal inputs
     */
    private static @NotNull String indexName(@NotNull String table, @NotNull IndexMeta index) {
        String suffix = index.unique() ? "_u" : "";
        String base = table + "_ix_" + String.join("_", index.columns()) + suffix;
        // The readable form carries neither method nor operator class, so a GIN index would collide
        // with
        // its BTREE twin (or a GIN twin of the other class): GIN always takes the fingerprint name.
        // A flagged index always takes the fingerprint name (DATABASE-POSTGRES-NAMING-14): the
        // readable
        // form carries no flag and would collide with the plain unique index over the same columns.
        boolean readable =
                index.method() == IndexMethod.BTREE
                        && !index.nullsNotDistinct()
                        && index.where().isEmpty()
                        && !table.contains("_ix_")
                        && !anyColumnContainsUnderscore(index.columns())
                        && !anyColumnEqualsUniqueSuffixMarker(index.columns())
                        && utf8Length(base) <= MAX_IDENTIFIER_LENGTH;
        if (readable) {
            return base;
        }
        return boundedFingerprintName(table, "_ix_", fingerprint(table, index), suffix);
    }

    /**
     * The deterministic physical foreign-key constraint name: {@code
     * <table>_fk_<column>}. The readable form is used only when it is provably unambiguous and fits the
     * limit; otherwise the readable tail is replaced by an 8-hex fingerprint of the definition, with
     * {@code table} truncated as needed, exactly like {@link #indexName}'s fallback:
     * <ul>
     *   <li>{@code table} or {@code column} contains the {@code _fk_} join token — the same token the
     *       readable form inserts between them, so either side embedding it makes the split point
     *       ambiguous (e.g. {@code foreignKeyName("orders", "user_fk_id")} and {@code
     *       foreignKeyName("orders_fk_user", "id")} would otherwise both render {@code
     *       orders_fk_user_fk_id}). Unlike {@link #indexName}, there is no separate underscore rule here —
     *       plain snake_case columns and table names are legal on this path, since a single {@code _fk_}
     *       join is unambiguous the same way a single-column {@code _ix_} join is; only the literal
     *       separator token itself is dangerous;</li>
     *   <li>the readable name's UTF-8 byte length would exceed the limit.</li>
     * </ul>
     */
    private static @NotNull String foreignKeyName(@NotNull String table, @NotNull String column) {
        String base = table + "_fk_" + column;
        boolean readable =
                !table.contains("_fk_")
                        && !column.contains("_fk_")
                        && utf8Length(base) <= MAX_IDENTIFIER_LENGTH;
        if (readable) {
            return base;
        }
        return boundedFingerprintName(table, "_fk_", fingerprint(table, column), "");
    }

    /** {@code true} if any column name contains the {@code _} join separator (see {@link #indexName}). */
    private static boolean anyColumnContainsUnderscore(@NotNull List<@NotNull String> columns) {
        for (String column : columns) {
            if (column.indexOf('_') >= 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code true} if any column name is literally {@code "u"} — the token the {@code _u} uniqueness
     * suffix would otherwise be indistinguishable from once joined (see {@link #indexName}).
     */
    private static boolean anyColumnEqualsUniqueSuffixMarker(
            @NotNull List<@NotNull String> columns) {
        for (String column : columns) {
            if ("u".equals(column)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds a {@code <table>_..._<fingerprint>[suffix]}-shaped physical name, truncating {@code table}
     * (by UTF-8 bytes, never splitting a multi-byte character) exactly as far as needed so the whole
     * result fits within PostgreSQL's {@value #MAX_IDENTIFIER_LENGTH}-byte identifier limit regardless of
     * how long {@code table} itself is. {@code table} still feeds {@code fingerprint} unshortened (both
     * {@link #indexName} and {@link #foreignKeyName} compute it before calling this method), so
     * truncating only the copy used for readability never changes determinism or uniqueness.
     */
    private static @NotNull String boundedFingerprintName(
            @NotNull String table,
            @NotNull String middle,
            @NotNull String fingerprint,
            @NotNull String suffix) {
        int fixedBytes = utf8Length(middle) + utf8Length(fingerprint) + utf8Length(suffix);
        int tableBudget = Math.max(MAX_IDENTIFIER_LENGTH - fixedBytes, 0);
        return truncateToUtf8Bytes(table, tableBudget) + middle + fingerprint + suffix;
    }

    /** {@code s}'s length in UTF-8 bytes — the unit {@value #MAX_IDENTIFIER_LENGTH} is specified in. */
    private static int utf8Length(@NotNull String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * Shortens {@code s} to at most {@code maxBytes} UTF-8 bytes, one CODE POINT at a time from the end —
     * simple and always correct (it re-measures the real byte length of an actual Java {@code String} on
     * every step, never decodes a partial byte sequence) at the cost of being O(n) re-measurements, which
     * is immaterial here: this only ever runs on already-short identifier fragments at schema-build time,
     * never in a request hot path.
     *
     * <p><b>Code points, not {@code char}s.</b> A supplementary character
     * (outside the BMP — e.g. many emoji) is TWO UTF-16 {@code char}s (a surrogate pair) but ONE code
     * point; cutting by {@code char} could leave an unpaired high surrogate as the new last character.
     * {@link String#getBytes(java.nio.charset.Charset)} then encodes that lone surrogate as the UTF-8
     * replacement byte {@code '?'} (0x3F) — silently violating both this method's own "never decodes a
     * partial byte sequence" contract (measuring a mangled 1-byte stand-in instead of the real 3-4 UTF-8
     * bytes of the code point that was actually there) and, downstream, the SQL identifier it is
     * embedded into (an unescaped {@code '?'} in an identifier is a syntax error, not merely an ugly
     * name). {@link String#offsetByCodePoints} always
     * steps by a whole code point, so a cut can never land inside a surrogate pair.
     */
    private static @NotNull String truncateToUtf8Bytes(@NotNull String s, int maxBytes) {
        String truncated = s;
        while (utf8Length(truncated) > maxBytes) {
            truncated =
                    truncated.substring(0, truncated.offsetByCodePoints(truncated.length(), -1));
        }
        return truncated;
    }

    /**
     * An 8-hex-digit deterministic fingerprint of {@code index}'s full definition, scoped to {@code
     * table}: {@link String#hashCode()} is specified by the JLS/{@code String} contract to always compute
     * the same value for the same character sequence, so this is stable across JVM runs (unlike, e.g.,
     * {@link Object#hashCode()}), which is exactly the determinism this naming scheme needs. A plain
     * {@link IndexMethod#BTREE} index hashes exactly the text it always did, so its name never changes; the
     * {@code nullsNotDistinct} flag ({@code DATABASE-POSTGRES-NAMING-14}) and a {@link IndexMethod#GIN}
     * index's method and operator class ({@code DATABASE-POSTGRES-NAMING-13}) are appended only when
     * present.
     *
     * @param table the physical table name
     * @param index the index definition
     * @return the fingerprint, eight lower-case hex digits, the same for equal inputs
     */
    private static @NotNull String fingerprint(@NotNull String table, @NotNull IndexMeta index) {
        String definition =
                table
                        + "|"
                        + String.join(",", index.columns())
                        + "|"
                        + index.unique()
                        + "|"
                        + index.where();
        if (index.nullsNotDistinct()) {
            // Appended only when set, so the text and name of an unflagged index never change.
            definition += "|nullsnotdistinct";
        }
        if (index.method() == IndexMethod.GIN) {
            // A BTREE index keeps the text above byte for byte (its name must not change); a GIN
            // index
            // appends its method and the operator class in PostgreSQL's own spelling.
            definition += "|gin|" + postgresOperatorClass(index.operatorClass());
        }
        return String.format("%08x", definition.hashCode());
    }

    /**
     * An 8-hex-digit deterministic fingerprint of a foreign key's definition ({@code table}, {@code
     * column}), the {@link #fingerprint(String, IndexMeta)} counterpart for {@link #foreignKeyName}.
     */
    private static @NotNull String fingerprint(@NotNull String table, @NotNull String column) {
        String definition = table + "|" + column;
        return String.format("%08x", definition.hashCode());
    }
}

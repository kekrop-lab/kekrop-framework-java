package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.SortDirection;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * SQL-text-level Bucket-A contract oracle for {@link PostgresDialect} (facts
 * DATABASE-POSTGRES-DML-1 to DATABASE-POSTGRES-NAMING-12): DML rendering, DDL rendering over the exhaustive {@code
 * SchemaOperation} switch, the type-mapping table, index/foreign-key naming determinism (including the
 * 63-byte/{@code where} fingerprint corner), and {@code NULLS LAST} on both sort directions. No live
 * database (the module doc) — {@code introspect}'s live-database coverage lives in {@code
 * kekrop-database-it}; real {@code ServiceLoader} discovery is covered separately in
 * {@link PostgresDialectServiceLoaderTest}.
 */
@DisplayName("PostgresDialect contract")
class PostgresDialectTest {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta USERS =
            new TableMeta(
                    "users",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null),
                            new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, false, null)),
                    List.of());

    /** An id-only entity shape (thread 4): surrogate id only, zero user attributes. */
    private static final TableMeta ID_ONLY =
            new TableMeta("id_only", SchemaMode.MANAGED, List.of(), List.of());

    // Pins DATABASE-POSTGRES-STRUCTURE-2.
    @Test
    @DisplayName("name() is the fixed selection key \"postgres\"")
    void nameIsPostgres() {
        assertThat(DIALECT.name()).isEqualTo("postgres");
        assertThat(PostgresDialect.NAME).isEqualTo("postgres");
    }

    // Pins DATABASE-POSTGRES-STRUCTURE-5.
    @Test
    @DisplayName(
            "supportedServerMajorVersion() declares major 18 — the server major-version "
                    + "guard in KekropDatabase's shared open path checks this value")
    void supportedServerMajorVersionIsEighteen() {
        assertThat(DIALECT.supportedServerMajorVersion()).isEqualTo(18);
    }

    // ------------------------------------------------------------------------------------------------
    // DML
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-DML-1.
    @Test
    @DisplayName("insertSql() omits the id column and binds every attribute in TableMeta order")
    void insertSqlOmitsIdAndBindsEveryAttributeInOrder() {
        DmlStatement statement = DIALECT.insertSql("app_users", USERS);

        assertThat(statement.sql()).isEqualTo("INSERT INTO app_users (name, active) VALUES (?, ?)");
        assertThat(statement.bindSlots())
                .containsExactly(new BindSlot.Attribute("name"), new BindSlot.Attribute("active"));
    }

    // Pins DATABASE-POSTGRES-DML-3.
    @Test
    @DisplayName("updateSql() rewrites every attribute (full-row) and binds id last")
    void updateSqlIsFullRowByIdWithIdBoundLast() {
        DmlStatement statement = DIALECT.updateSql("app_users", USERS, null);

        assertThat(statement.sql())
                .isEqualTo("UPDATE app_users SET name = ?, active = ? WHERE id = ?");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.Attribute("name"),
                        new BindSlot.Attribute("active"),
                        new BindSlot.Id());
    }

    // Pins DATABASE-POSTGRES-DML-4.
    @Test
    @DisplayName(
            "updateSql(versionPredicate) AND-extends the WHERE clause after id, binding the "
                    + "predicate's own value AFTER the id bind slot")
    void updateSqlWithVersionPredicateAndExtendsWhereClauseAfterId() {
        WherePredicate versionPredicate =
                new WherePredicate.Comparison("version", WherePredicate.Operator.EQ, 0);

        DmlStatement statement = DIALECT.updateSql("app_users", USERS, versionPredicate);

        assertThat(statement.sql())
                .isEqualTo(
                        "UPDATE app_users SET name = ?, active = ? WHERE id = ? AND version = ?");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.Attribute("name"),
                        new BindSlot.Attribute("active"),
                        new BindSlot.Id(),
                        new BindSlot.WhereValue(0));
    }

    // Pins DATABASE-POSTGRES-DML-4.
    @Test
    @DisplayName(
            "updateSql(versionPredicate = IsNull) AND-extends the WHERE clause with no extra bind "
                    + "slot — a NULL current version has no placeholder to bind")
    void updateSqlWithIsNullVersionPredicateAddsNoBindSlot() {
        WherePredicate versionPredicate = new WherePredicate.IsNull("version");

        DmlStatement statement = DIALECT.updateSql("app_users", USERS, versionPredicate);

        assertThat(statement.sql())
                .isEqualTo(
                        "UPDATE app_users SET name = ?, active = ? WHERE id = ? AND version IS NULL");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.Attribute("name"),
                        new BindSlot.Attribute("active"),
                        new BindSlot.Id());
    }

    // Pins DATABASE-POSTGRES-DML-2.
    @Test
    @DisplayName(
            "insertSql() on a TableMeta with no attributes renders INSERT INTO t DEFAULT VALUES — "
                    + "the id-only entity shape")
    void insertSqlWithNoAttributesRendersDefaultValues() {
        DmlStatement statement = DIALECT.insertSql("app_id_only", ID_ONLY);

        assertThat(statement.sql()).isEqualTo("INSERT INTO app_id_only DEFAULT VALUES");
        assertThat(statement.bindSlots()).isEmpty();
    }

    // Pins DATABASE-POSTGRES-DML-5.
    @Test
    @DisplayName(
            "updateSql() on a TableMeta with no attributes fails fast — an id-only entity has "
                    + "nothing to update")
    void updateSqlWithNoAttributesFailsFast() {
        assertThatThrownBy(() -> DIALECT.updateSql("app_id_only", ID_ONLY, null))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("app_id_only")
                .hasMessageContaining("TableMeta carries no attributes()");
    }

    // Pins DATABASE-POSTGRES-DML-6.
    @Test
    @DisplayName("selectByIdSql() selects the full row by id")
    void selectByIdSqlSelectsFullRowById() {
        DmlStatement statement = DIALECT.selectByIdSql("app_users", USERS);

        assertThat(statement.sql()).isEqualTo("SELECT * FROM app_users WHERE id = ?");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.Id());
    }

    // Pins DATABASE-POSTGRES-DML-7.
    @Test
    @DisplayName("deleteSql() deletes by id")
    void deleteSqlDeletesById() {
        DmlStatement statement = DIALECT.deleteSql("app_users", USERS);

        assertThat(statement.sql()).isEqualTo("DELETE FROM app_users WHERE id = ?");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.Id());
    }

    // Pins DATABASE-POSTGRES-DML-13, DATABASE-CORE-DIALECT-27.
    @Test
    @DisplayName(
            "deleteWhereSql(where) deletes by the rendered predicate with its own bind slots and no Id slot")
    void deleteWhereSqlDeletesByThePredicate() {
        WherePredicate where =
                new WherePredicate.And(
                        List.of(
                                new WherePredicate.Comparison(
                                        "active", WherePredicate.Operator.EQ, 0),
                                new WherePredicate.IsNull("email")));

        DmlStatement statement = DIALECT.deleteWhereSql("app_users", USERS, where);

        assertThat(statement.sql())
                .isEqualTo("DELETE FROM app_users WHERE (active = ? AND email IS NULL)");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }

    // Pins DATABASE-POSTGRES-DML-14, DATABASE-CORE-DIALECT-28.
    @Test
    @DisplayName(
            "lockedBatchSelectSql() orders by id and writes the limit and FOR UPDATE into the text")
    void lockedBatchSelectSqlWritesTheLimitIntoTheStatement() {
        WherePredicate where =
                new WherePredicate.Comparison("active", WherePredicate.Operator.EQ, 0);

        DmlStatement statement = DIALECT.lockedBatchSelectSql("app_users", USERS, where, 500);

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT * FROM app_users WHERE active = ? ORDER BY id LIMIT 500 FOR UPDATE");
        // The limit is text, not a slot: only the predicate's own slots are bound.
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }

    // Pins DATABASE-CORE-DIALECT-28.
    @Test
    @DisplayName("lockedBatchSelectSql() rejects a limit below 1")
    void lockedBatchSelectSqlRejectsAnEmptyLimit() {
        assertThatThrownBy(() ->
                        DIALECT.lockedBatchSelectSql(
                                "app_users", USERS, new WherePredicate.All(), 0))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("limit");
    }

    // Pins DATABASE-POSTGRES-DML-8.
    @Test
    @DisplayName("countSql(where = null) counts the whole table, with no bind slots")
    void countSqlWithoutWhereCountsWholeTable() {
        DmlStatement statement = DIALECT.countSql("app_users", USERS, null);

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM app_users");
        assertThat(statement.bindSlots()).isEmpty();
    }

    // Pins DATABASE-POSTGRES-DML-8, DATABASE-POSTGRES-WHERE-2.
    @Test
    @DisplayName("countSql(where) renders a WHERE clause and binds the flattened value index")
    void countSqlWithWhereRendersWhereClauseAndBindsValueIndex() {
        WherePredicate where =
                new WherePredicate.Comparison("active", WherePredicate.Operator.EQ, 0);

        DmlStatement statement = DIALECT.countSql("app_users", USERS, where);

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM app_users WHERE active = ?");
        assertThat(statement.bindSlots()).containsExactly(new BindSlot.WhereValue(0));
    }

    // Pins DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-2, DATABASE-POSTGRES-WHERE-3,
    // DATABASE-POSTGRES-WHERE-4, DATABASE-POSTGRES-WHERE-9.
    @Test
    @DisplayName(
            "countSql(where) exhaustively renders every WherePredicate operator/composite kind")
    void countSqlRendersEveryWherePredicateKind() {
        WherePredicate where =
                new WherePredicate.And(
                        List.of(
                                new WherePredicate.Or(
                                        List.of(
                                                new WherePredicate.Comparison(
                                                        "age", WherePredicate.Operator.GTE, 0),
                                                new WherePredicate.Comparison(
                                                        "age", WherePredicate.Operator.LTE, 1))),
                                new WherePredicate.Not(new WherePredicate.IsNull("name")),
                                // A ColumnType with no array mapping keeps the expanded IN (?, ...)
                                // rendering —
                                // chosen here so this "exhaustively renders every kind" test keeps
                                // testing that shape
                                // too, alongside the dedicated ANY()-array tests below.
                                new WherePredicate.In("id", ColumnType.DATE, List.of(2, 3)),
                                new WherePredicate.Comparison(
                                        "name", WherePredicate.Operator.LIKE, 4),
                                new WherePredicate.Comparison(
                                        "name", WherePredicate.Operator.NOT_EQ, 5),
                                new WherePredicate.Comparison("age", WherePredicate.Operator.LT, 6),
                                new WherePredicate.Comparison("age", WherePredicate.Operator.GT, 7),
                                new WherePredicate.IsNotNull("active")));

        DmlStatement statement = DIALECT.countSql("app_users", USERS, where);

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT COUNT(*) FROM app_users WHERE "
                                + "((age >= ? OR age <= ?) AND NOT (name IS NULL) AND id IN (?, ?) AND name LIKE ? "
                                + "AND name <> ? AND age < ? AND age > ? AND active IS NOT NULL)");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.WhereValue(0),
                        new BindSlot.WhereValue(1),
                        new BindSlot.WhereValue(2),
                        new BindSlot.WhereValue(3),
                        new BindSlot.WhereValue(4),
                        new BindSlot.WhereValue(5),
                        new BindSlot.WhereValue(6),
                        new BindSlot.WhereValue(7));
    }

    // Pins DATABASE-POSTGRES-DML-9.
    @Test
    @DisplayName(
            "pagedSelectSql(paged = false) renders ORDER BY with no LIMIT/OFFSET clause or bind slots")
    void pagedSelectSqlUnpagedRendersOrderByWithNullsLastAndNoLimitOffset() {
        DmlStatement statement =
                DIALECT.pagedSelectSql(
                        "app_users",
                        USERS,
                        List.of(new SortKey("id", SortDirection.ASC)),
                        false,
                        null);

        assertThat(statement.sql()).isEqualTo("SELECT * FROM app_users ORDER BY id ASC NULLS LAST");
        assertThat(statement.bindSlots()).isEmpty();
    }

    // Pins DATABASE-POSTGRES-DML-9.
    @Test
    @DisplayName(
            "pagedSelectSql(paged = true) renders WHERE, multiple sort keys, and LIMIT ? OFFSET ? bind slots")
    void pagedSelectSqlPagedRendersWhereMultipleSortKeysAndLimitOffsetLast() {
        WherePredicate where = new WherePredicate.IsNotNull("active");

        DmlStatement statement =
                DIALECT.pagedSelectSql(
                        "app_users",
                        USERS,
                        List.of(
                                new SortKey("name", SortDirection.DESC),
                                new SortKey("id", SortDirection.ASC)),
                        true,
                        where);

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT * FROM app_users WHERE active IS NOT NULL ORDER BY name DESC NULLS LAST, id ASC NULLS LAST"
                                + " LIMIT ? OFFSET ?");
        assertThat(statement.bindSlots())
                .containsExactly(new BindSlot.Limit(), new BindSlot.Offset());
    }

    // Pins DATABASE-POSTGRES-DML-10.
    @Test
    @DisplayName(
            "NULLS LAST is rendered explicitly for both ASC and DESC sort keys — PostgreSQL's own "
                    + "default flips to NULLS FIRST on DESC, which would break the framework-wide rule")
    void nullsLastIsRenderedForBothSortDirections() {
        DmlStatement statement =
                DIALECT.pagedSelectSql(
                        "app_users",
                        USERS,
                        List.of(
                                new SortKey("name", SortDirection.ASC),
                                new SortKey("id", SortDirection.DESC)),
                        false,
                        null);

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT * FROM app_users ORDER BY name ASC NULLS LAST, id DESC NULLS LAST");
    }

    // Pins DATABASE-POSTGRES-DML-12.
    @Test
    @DisplayName(
            "pagedSelectWithTotalSql() renders the COUNT(*) OVER() window total under the reserved "
                    + "alias, always with LIMIT ? OFFSET ? bind slots (part 1)")
    void pagedSelectWithTotalSqlRendersWindowTotalAndAlwaysPagesLastBindSlots() {
        DmlStatement statement =
                DIALECT.pagedSelectWithTotalSql(
                        "app_users", USERS, List.of(new SortKey("id", SortDirection.ASC)), null);

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT *, COUNT(*) OVER() AS kekrop_count_total FROM app_users ORDER BY id ASC NULLS LAST "
                                + "LIMIT ? OFFSET ?");
        assertThat(statement.bindSlots())
                .containsExactly(new BindSlot.Limit(), new BindSlot.Offset());
        assertThat(Dialect.COUNT_TOTAL_COLUMN_ALIAS).isEqualTo("kekrop_count_total");
    }

    // Pins DATABASE-POSTGRES-DML-10, DATABASE-POSTGRES-DML-12.
    @Test
    @DisplayName(
            "pagedSelectWithTotalSql() renders WHERE and multiple sort keys before LIMIT ? OFFSET ?, "
                    + "with the where bind slot(s) first — the same shape as pagedSelectSql(paged = true)")
    void pagedSelectWithTotalSqlRendersWhereAndMultipleSortKeys() {
        WherePredicate where = new WherePredicate.IsNotNull("active");

        DmlStatement statement =
                DIALECT.pagedSelectWithTotalSql(
                        "app_users",
                        USERS,
                        List.of(
                                new SortKey("name", SortDirection.DESC),
                                new SortKey("id", SortDirection.ASC)),
                        where);

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT *, COUNT(*) OVER() AS kekrop_count_total FROM app_users WHERE active IS NOT NULL "
                                + "ORDER BY name DESC NULLS LAST, id ASC NULLS LAST LIMIT ? OFFSET ?");
        assertThat(statement.bindSlots())
                .containsExactly(new BindSlot.Limit(), new BindSlot.Offset());
    }

    // ------------------------------------------------------------------------------------------------
    // Physical type mapping
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-DDL-5.
    @Test
    @DisplayName("STRING maps to varchar(length)")
    void stringMapsToVarcharWithLength() {
        AttributeMeta attribute =
                new AttributeMeta("bio", ColumnType.STRING, 120, -1, -1, false, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN bio varchar(120)");
    }

    // Pins DATABASE-POSTGRES-TYPES-1, DATABASE-CORE-RECONCILE-23.
    @Test
    @DisplayName("JSONB maps to jsonb, with no length or precision suffix")
    void jsonbMapsToJsonb() {
        AttributeMeta attribute =
                new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN doc jsonb");
    }

    // Pins DATABASE-POSTGRES-TYPES-1.
    @Test
    @DisplayName("TEXT maps to text")
    void textMapsToText() {
        AttributeMeta attribute =
                new AttributeMeta("notes", ColumnType.TEXT, -1, -1, -1, false, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN notes text");
    }

    // Pins DATABASE-POSTGRES-TYPES-1.
    @Test
    @DisplayName("INT maps to integer")
    void intMapsToInteger() {
        AttributeMeta attribute = new AttributeMeta("age", ColumnType.INT, -1, -1, -1, false, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN age integer");
    }

    // Pins DATABASE-POSTGRES-TYPES-1.
    @Test
    @DisplayName("LONG maps to bigint")
    void longMapsToBigint() {
        AttributeMeta attribute =
                new AttributeMeta("balance", ColumnType.LONG, -1, -1, -1, false, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN balance bigint");
    }

    // Pins DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-DDL-5.
    @Test
    @DisplayName("BOOL maps to boolean, and notNull renders a trailing NOT NULL")
    void boolMapsToBooleanAndNotNullIsRendered() {
        AttributeMeta attribute =
                new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, true, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN active boolean NOT NULL");
    }

    // Pins DATABASE-POSTGRES-TYPES-1.
    @Test
    @DisplayName("DECIMAL maps to numeric(precision, scale)")
    void decimalMapsToNumericWithPrecisionAndScale() {
        AttributeMeta attribute =
                new AttributeMeta("amount", ColumnType.DECIMAL, -1, 12, 2, false, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN amount numeric(12, 2)");
    }

    // Pins DATABASE-POSTGRES-TYPES-1.
    @Test
    @DisplayName("DATE maps to date")
    void dateMapsToDate() {
        AttributeMeta attribute =
                new AttributeMeta("birthday", ColumnType.DATE, -1, -1, -1, false, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN birthday date");
    }

    // Pins DATABASE-POSTGRES-TYPES-1.
    @Test
    @DisplayName("TIMESTAMP maps to timestamptz, never the zone-less timestamp trap")
    void timestampMapsToTimestamptzNeverZonelessTimestamp() {
        AttributeMeta attribute =
                new AttributeMeta("created_at", ColumnType.TIMESTAMP, -1, -1, -1, true, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("app_t", attribute)))
                .containsExactly("ALTER TABLE app_t ADD COLUMN created_at timestamptz NOT NULL");
    }

    // ------------------------------------------------------------------------------------------------
    // DDL — every SchemaOperation kind
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-DDL-2, DATABASE-POSTGRES-DDL-5.
    @Test
    @DisplayName(
            "CreateTable emits the identity id column first, ALWAYS (never BY DEFAULT), then user "
                    + "attributes — never embeds indexes")
    void createTableEmitsIdentityIdColumnFirstThenUserAttributes() {
        TableMeta physicalUsers =
                new TableMeta("app_users", SchemaMode.MANAGED, USERS.attributes(), List.of());

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateTable(physicalUsers));

        assertThat(rendered)
                .containsExactly(
                        "CREATE TABLE app_users (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                                + "name varchar(255) NOT NULL, active boolean)");
    }

    // Pins DATABASE-POSTGRES-DDL-6.
    @Test
    @DisplayName("DropColumn drops plain — no IF EXISTS, no CASCADE")
    void dropColumnDropsPlain() {
        assertThat(DIALECT.ddl(new SchemaOperation.DropColumn("app_users", "legacy")))
                .containsExactly("ALTER TABLE app_users DROP COLUMN legacy");
    }

    // Pins DATABASE-POSTGRES-DDL-8.
    @Test
    @DisplayName("AlterColumnLength alters the column to its new physical type")
    void alterColumnLengthAltersToNewPhysicalType() {
        AttributeMeta attribute =
                new AttributeMeta("name", ColumnType.STRING, 500, -1, -1, true, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AlterColumnLength("app_users", attribute)))
                .containsExactly("ALTER TABLE app_users ALTER COLUMN name TYPE varchar(500)");
    }

    // Pins DATABASE-POSTGRES-DDL-9.
    @Test
    @DisplayName("AlterColumnNotNull(true) sets the constraint")
    void alterColumnNotNullSetsConstraint() {
        assertThat(DIALECT.ddl(new SchemaOperation.AlterColumnNotNull("app_users", "name", true)))
                .containsExactly("ALTER TABLE app_users ALTER COLUMN name SET NOT NULL");
    }

    // Pins DATABASE-POSTGRES-DDL-9.
    @Test
    @DisplayName("AlterColumnNotNull(false) drops the constraint")
    void alterColumnNotNullDropsConstraint() {
        assertThat(DIALECT.ddl(new SchemaOperation.AlterColumnNotNull("app_users", "name", false)))
                .containsExactly("ALTER TABLE app_users ALTER COLUMN name DROP NOT NULL");
    }

    // Pins DATABASE-POSTGRES-DDL-10, DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName(
            "BackfillColumn(LONG) renders an UPDATE with a plain numeric literal, guarded to the "
                    + "still-NULL rows only")
    void backfillColumnRendersLongLiteral() {
        AttributeMeta version =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);

        assertThat(DIALECT.ddl(new SchemaOperation.BackfillColumn("app_users", version, 1L)))
                .containsExactly("UPDATE app_users SET version = 1 WHERE version IS NULL");
    }

    // Pins DATABASE-POSTGRES-DDL-26.
    @Test
    @DisplayName(
            "BackfillColumn fails fast for a ColumnType without a literal, naming the type and the "
                    + "column — never guesses at quoting")
    void backfillColumnFailsFastForUnsupportedType() {
        AttributeMeta price = new AttributeMeta("price", ColumnType.DECIMAL, -1, 10, 2, true, null);

        assertThatThrownBy(() ->
                        DIALECT.ddl(
                                new SchemaOperation.BackfillColumn(
                                        "app_users", price, new BigDecimal("1.50"))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("DECIMAL")
                .hasMessageContaining("price");
    }

    /** A representative enum type for the {@code ColumnType.ENUM} sweep entry below — nothing
     * about the sample's own constants matters, only that {@code AttributeMeta(ENUM, ...).accepts(...)}
     * has a real enum value to pass. */
    private enum SampleBackfillEnum {
        SAMPLE
    }

    // Pins DATABASE-POSTGRES-DDL-26, DATABASE-POSTGRES-DDL-12, DATABASE-CORE-CRUD-21.
    @Test
    @DisplayName(
            "BackfillColumn fails fast for EVERY ColumnType without a literal, not merely the one "
                    + "DECIMAL sample above — an unimplemented literal renderer that renders something "
                    + "instead of throwing, for any constant this exhaustive sweep did not individually name, is "
                    + "an injection surface")
    void backfillColumnFailsFastForEveryUnsupportedColumnTypeExhaustively() {
        // One representative accepted Java value per ColumnType (ColumnType.accepts), other than
        // LONG,
        // so BackfillColumn's own constructor-level accepts() guard never masks this dialect-level
        // sweep.
        Map<ColumnType, Object> representativeValues =
                Map.of(
                        ColumnType.DECIMAL,
                        new BigDecimal("1.23"),
                        ColumnType.DATE,
                        LocalDate.of(2026, 1, 1),
                        ColumnType.TIMESTAMP,
                        Instant.EPOCH,
                        // ENUM joins the sweep the same way TIMESTAMP/DATE etc. do — no
                        // representative
                        // caller exists for its own literal rendering either, exactly like every
                        // other member
                        // here besides LONG.
                        ColumnType.ENUM,
                        SampleBackfillEnum.SAMPLE,
                        ColumnType.JSONB,
                        "{}",
                        // A BYTES value is only ever a bound parameter (DATABASE-CORE-CRUD-21), so
                        // it never has a literal either.
                        ColumnType.BYTES,
                        new byte[] {1, 2, 3});

        assertThat(representativeValues.keySet())
                .as(
                        "this sweep must cover every ColumnType constant without a literal — update it if the enum "
                                + "grows")
                .containsExactlyInAnyOrderElementsOf(
                        EnumSet.complementOf(
                                EnumSet.of(
                                        ColumnType.LONG,
                                        ColumnType.INT,
                                        ColumnType.BOOL,
                                        ColumnType.STRING,
                                        ColumnType.TEXT,
                                        ColumnType.UUID)));

        for (Map.Entry<ColumnType, Object> entry : representativeValues.entrySet()) {
            ColumnType type = entry.getKey();
            AttributeMeta column =
                    new AttributeMeta(
                            "col",
                            type,
                            type.supportsLength() ? 10 : -1,
                            type.supportsPrecisionScale() ? 5 : -1,
                            type.supportsPrecisionScale() ? 2 : -1,
                            true,
                            null);

            assertThatThrownBy(() ->
                            DIALECT.ddl(
                                    new SchemaOperation.BackfillColumn(
                                            "app_t", column, entry.getValue())))
                    .as("ColumnType.%s must fail fast, never render a literal", type)
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining(type.name());
        }
    }

    // Pins DATABASE-POSTGRES-DDL-10.
    @Test
    @DisplayName(
            "SetNotNull renders the same SET NOT NULL form as AlterColumnNotNull(true), as the "
                    + "seeding triple's fixed final step")
    void setNotNullRendersSetNotNullConstraint() {
        assertThat(DIALECT.ddl(new SchemaOperation.SetNotNull("app_users", "version")))
                .containsExactly("ALTER TABLE app_users ALTER COLUMN version SET NOT NULL");
    }

    // Pins DATABASE-POSTGRES-DDL-19.
    @Test
    @DisplayName(
            "externalIdBackfillDdl() renders a database-generated per-row UPDATE using uuidv7(), "
                    + "cast to text, guarded to the still-NULL rows only")
    void externalIdBackfillDdlRendersDatabaseGeneratedPerRowUpdate() {
        AttributeMeta externalId =
                new AttributeMeta(
                        "external_id",
                        ColumnType.STRING,
                        36,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        true,
                        null);

        assertThat(DIALECT.externalIdBackfillDdl("app_users", externalId))
                .containsExactly(
                        "UPDATE app_users SET external_id = uuidv7()::text WHERE external_id IS NULL");
    }

    // Pins DATABASE-POSTGRES-DDL-19.
    @Test
    @DisplayName(
            "ddl(BackfillGeneratedExternalId) routes through externalIdBackfillDdl() — the exhaustive "
                    + "switch's own delegation for this SchemaOperation kind")
    void ddlBackfillGeneratedExternalIdDelegatesToExternalIdBackfillDdl() {
        AttributeMeta externalId =
                new AttributeMeta(
                        "external_id",
                        ColumnType.STRING,
                        36,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        true,
                        null);

        assertThat(
                        DIALECT.ddl(
                                new SchemaOperation.BackfillGeneratedExternalId(
                                        "app_users", externalId)))
                .containsExactly(
                        "UPDATE app_users SET external_id = uuidv7()::text WHERE external_id IS NULL");
    }

    // Pins DATABASE-POSTGRES-DDL-21.
    @Test
    @DisplayName(
            "timestampBackfillDdl() renders a database-generated UPDATE using now(), guarded to the "
                    + "still-NULL rows only")
    void timestampBackfillDdlRendersDatabaseGeneratedUpdate() {
        AttributeMeta createdAt =
                new AttributeMeta(
                        "created_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        true,
                        false,
                        null);

        assertThat(DIALECT.timestampBackfillDdl("app_users", createdAt))
                .containsExactly(
                        "UPDATE app_users SET created_at = now() WHERE created_at IS NULL");
    }

    // Pins DATABASE-POSTGRES-DDL-21.
    @Test
    @DisplayName(
            "ddl(BackfillGeneratedTimestamp) routes through timestampBackfillDdl() — the exhaustive "
                    + "switch's own delegation for this SchemaOperation kind")
    void ddlBackfillGeneratedTimestampDelegatesToTimestampBackfillDdl() {
        AttributeMeta updatedAt =
                new AttributeMeta(
                        "updated_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        true,
                        null);

        assertThat(
                        DIALECT.ddl(
                                new SchemaOperation.BackfillGeneratedTimestamp(
                                        "app_users", updatedAt)))
                .containsExactly(
                        "UPDATE app_users SET updated_at = now() WHERE updated_at IS NULL");
    }

    // --- changeLogDdl — declarative change-log operations --------

    // Pins DATABASE-POSTGRES-CHANGELOG-7.
    @Test
    @DisplayName("changeLogDdl(RenameColumn) renders ALTER TABLE ... RENAME COLUMN ... TO ...")
    void changeLogDdlRenameColumnRendersRenameColumn() {
        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.RenameColumn(
                                        "app_users", "name", "full_name")))
                .containsExactly("ALTER TABLE app_users RENAME COLUMN name TO full_name");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-7.
    @Test
    @DisplayName("changeLogDdl(RenameTable) renders ALTER TABLE ... RENAME TO ...")
    void changeLogDdlRenameTableRendersRenameTo() {
        assertThat(DIALECT.changeLogDdl(new ChangeLogOperation.RenameTable("app_old", "app_new")))
                .containsExactly("ALTER TABLE app_old RENAME TO app_new");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-7.
    @Test
    @DisplayName(
            "changeLogDdl(DropColumn) drops plain - no IF EXISTS, no CASCADE, matching ddl(DropColumn)")
    void changeLogDdlDropColumnDropsPlain() {
        assertThat(DIALECT.changeLogDdl(new ChangeLogOperation.DropColumn("app_users", "legacy")))
                .containsExactly("ALTER TABLE app_users DROP COLUMN legacy");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-7.
    @Test
    @DisplayName(
            "changeLogDdl(DropTable) drops plain - no IF EXISTS, no CASCADE, matching ddl(DropTable)")
    void changeLogDdlDropTableDropsPlain() {
        assertThat(DIALECT.changeLogDdl(new ChangeLogOperation.DropTable("app_legacy")))
                .containsExactly("DROP TABLE app_legacy");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-8.
    @Test
    @DisplayName(
            "changeLogDdl(ChangeType) renders ALTER TABLE ... ALTER COLUMN ... TYPE ... USING (...), "
                    + "the target physical type coming from the same physicalType() mapping ddl(AlterColumnLength) uses")
    void changeLogDdlChangeTypeRendersAlterColumnTypeUsing() {
        AttributeMeta to = new AttributeMeta("age", ColumnType.LONG, -1, -1, -1, true, null);

        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.ChangeType(
                                        "app_users", "age", to, "age::bigint")))
                .containsExactly(
                        "ALTER TABLE app_users ALTER COLUMN age TYPE bigint USING (age::bigint)");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-8.
    @Test
    @DisplayName(
            "changeLogDdl(ChangeType) carries a narrowing target's using expression verbatim - the "
                    + "user owns what happens to values that do not fit")
    void changeLogDdlChangeTypeCarriesNarrowingUsingVerbatim() {
        AttributeMeta narrowed =
                new AttributeMeta("name", ColumnType.STRING, 10, -1, -1, true, null);

        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.ChangeType(
                                        "app_users", "name", narrowed, "left(name, 10)")))
                .containsExactly(
                        "ALTER TABLE app_users ALTER COLUMN name TYPE varchar(10) USING (left(name, 10))");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-8, DATABASE-POSTGRES-COLLATION-1.
    @Test
    @DisplayName(
            "changeLogDdl(ChangeType) renders COLLATE between the physical type and USING exactly when "
                    + "the target declares a collation, the name quoted as an identifier")
    void changeLogDdlChangeTypeRendersTheDeclaredCollationQuoted() {
        AttributeMeta to =
                new AttributeMeta(
                        "name", ColumnType.STRING, 10, -1, -1, true, null, null, "ru-x-icu");

        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.ChangeType(
                                        "app_users", "name", to, "name::varchar(10)")))
                .containsExactly(
                        "ALTER TABLE app_users ALTER COLUMN name TYPE varchar(10) COLLATE \"ru-x-icu\" "
                                + "USING (name::varchar(10))");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-8, DATABASE-POSTGRES-COLLATION-1.
    @Test
    @DisplayName(
            "changeLogDdl(ChangeType) doubles a double quote inside the declared collation name")
    void changeLogDdlChangeTypeDoublesAQuoteInsideTheCollationName() {
        AttributeMeta to =
                new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null, null, "a\"b");

        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.ChangeType(
                                        "app_users", "name", to, "name::text")))
                .containsExactly(
                        "ALTER TABLE app_users ALTER COLUMN name TYPE text COLLATE \"a\"\"b\" "
                                + "USING (name::text)");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-COLLATION-1.
    @Test
    @DisplayName(
            "changeLogDdl(AddColumn) creates a column with a declared collation collated, and a "
                    + "column with none renders no COLLATE")
    void changeLogDdlAddColumnRendersTheDeclaredCollation() {
        AttributeMeta collated =
                new AttributeMeta("label", ColumnType.STRING, 30, -1, -1, false, null, null, "C");
        AttributeMeta plain =
                new AttributeMeta("label", ColumnType.STRING, 30, -1, -1, false, null);

        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.AddColumn(
                                        "app_users",
                                        collated,
                                        new ChangeLogOperation.Fill.Constant("x"))))
                .first()
                .asString()
                .contains("ADD COLUMN label varchar(30) COLLATE \"C\"");
        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.AddColumn(
                                        "app_users",
                                        plain,
                                        new ChangeLogOperation.Fill.Constant("x"))))
                .first()
                .asString()
                .doesNotContain("COLLATE");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9.
    @Test
    @DisplayName(
            "changeLogDdl(AddColumn, Fill.Constant) renders the add-nullable -> backfill -> "
                    + "SetNotNull triple, reusing ddl(SchemaOperation)'s own rendering for each step")
    void changeLogDdlAddColumnWithConstantFillRendersTheSeedingTriple() {
        AttributeMeta desired = new AttributeMeta("score", ColumnType.LONG, -1, -1, -1, true, null);

        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.AddColumn(
                                        "app_users",
                                        desired,
                                        new ChangeLogOperation.Fill.Constant(0L))))
                .containsExactly(
                        "ALTER TABLE app_users ADD COLUMN score bigint",
                        "UPDATE app_users SET score = 0 WHERE score IS NULL",
                        "ALTER TABLE app_users ALTER COLUMN score SET NOT NULL");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9.
    @Test
    @DisplayName(
            "changeLogDdl(AddColumn, Fill.RandomUuid) reuses externalIdBackfillDdl()'s own "
                    + "database-generated per-row UPDATE for an ordinary user column")
    void changeLogDdlAddColumnWithRandomUuidFillReusesExternalIdBackfillDdl() {
        AttributeMeta desired =
                new AttributeMeta("public_id", ColumnType.STRING, 36, -1, -1, true, null);

        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.AddColumn(
                                        "app_users",
                                        desired,
                                        new ChangeLogOperation.Fill.RandomUuid())))
                .containsExactly(
                        "ALTER TABLE app_users ADD COLUMN public_id varchar(36)",
                        "UPDATE app_users SET public_id = uuidv7()::text WHERE public_id IS NULL",
                        "ALTER TABLE app_users ALTER COLUMN public_id SET NOT NULL");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-20.
    @Test
    @DisplayName(
            "changeLogDdl(AddColumn, Fill.RandomUuid) on a UUID column renders the add-nullable -> "
                    + "uuidv7() backfill with no ::text cast -> SetNotNull triple")
    void changeLogDdlAddColumnWithRandomUuidFillOnAUuidColumnWritesANativeUuidWithoutACast() {
        AttributeMeta desired =
                new AttributeMeta("public_id", ColumnType.UUID, -1, -1, -1, true, null);

        List<String> ddl =
                DIALECT.changeLogDdl(
                        new ChangeLogOperation.AddColumn(
                                "app_users", desired, new ChangeLogOperation.Fill.RandomUuid()));

        assertThat(ddl)
                .containsExactly(
                        "ALTER TABLE app_users ADD COLUMN public_id uuid",
                        "UPDATE app_users SET public_id = uuidv7() WHERE public_id IS NULL",
                        "ALTER TABLE app_users ALTER COLUMN public_id SET NOT NULL");
        assertThat(String.join(" ", ddl)).doesNotContain("::text");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9.
    @Test
    @DisplayName(
            "changeLogDdl(AddColumn) for a NULLABLE desired column skips the final SetNotNull step - "
                    + "there is nothing to tighten")
    void changeLogDdlAddColumnForANullableColumnSkipsSetNotNull() {
        AttributeMeta desired =
                new AttributeMeta("bonus", ColumnType.LONG, -1, -1, -1, false, null);

        assertThat(
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.AddColumn(
                                        "app_users",
                                        desired,
                                        new ChangeLogOperation.Fill.Constant(0L))))
                .containsExactly(
                        "ALTER TABLE app_users ADD COLUMN bonus bigint",
                        "UPDATE app_users SET bonus = 0 WHERE bonus IS NULL");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-10, DATABASE-POSTGRES-DDL-26.
    @Test
    @DisplayName(
            "changeLogDdl(AddColumn, Fill.Constant) fails fast for a ColumnType without a literal, "
                    + "exactly like ddl(BackfillColumn)")
    void changeLogDdlAddColumnWithConstantFillFailsFastForUnsupportedType() {
        AttributeMeta desired =
                new AttributeMeta("price", ColumnType.DECIMAL, -1, 10, 2, true, null);

        assertThatThrownBy(() ->
                        DIALECT.changeLogDdl(
                                new ChangeLogOperation.AddColumn(
                                        "app_users",
                                        desired,
                                        new ChangeLogOperation.Fill.Constant(
                                                new BigDecimal("1.50")))))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("DECIMAL")
                .hasMessageContaining("price");
    }

    // Pins DATABASE-POSTGRES-DDL-13, DATABASE-POSTGRES-NAMING-1.
    @Test
    @DisplayName("CreateIndex (non-unique, no where) uses the plain deterministic name")
    void createIndexNonUniqueUsesDeterministicName() {
        IndexMeta index = new IndexMeta(List.of("name"), false, "");

        assertThat(DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index)))
                .containsExactly("CREATE INDEX app_users_ix_name ON app_users (name)");
    }

    // Pins DATABASE-POSTGRES-DDL-13, DATABASE-POSTGRES-NAMING-1.
    @Test
    @DisplayName("CreateIndex (unique, multi-column) appends the _u suffix")
    void createIndexUniqueMultiColumnAppendsUSuffix() {
        IndexMeta index = new IndexMeta(List.of("name", "active"), true, "");

        assertThat(DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index)))
                .containsExactly(
                        "CREATE UNIQUE INDEX app_users_ix_name_active_u ON app_users (name, active)");
    }

    // Pins DATABASE-POSTGRES-DDL-13, DATABASE-POSTGRES-NAMING-14, DATABASE-ANNOTATION-19.
    @Test
    @DisplayName(
            "CreateIndex of a unique index with nullsNotDistinct ends the statement with NULLS NOT "
                    + "DISTINCT after the column list, under the fingerprint name, as one statement")
    void createIndexUniqueNullsNotDistinctRendersTheClauseAfterTheColumnList() {
        IndexMeta index =
                new IndexMeta(
                        List.of("name", "active"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index));

        assertThat(rendered).hasSize(1);
        assertThat(rendered.getFirst())
                .matches(
                        "CREATE UNIQUE INDEX app_users_ix_[0-9a-f]{8}_u ON app_users \\(name, active\\) "
                                + "NULLS NOT DISTINCT");
    }

    // Pins DATABASE-POSTGRES-DDL-14, DATABASE-POSTGRES-DDL-13, DATABASE-POSTGRES-NAMING-14.
    @Test
    @DisplayName(
            "CreateIndex of a unique index with nullsNotDistinct and a where predicate renders WHERE "
                    + "after NULLS NOT DISTINCT, plus the COMMENT ON INDEX statement carrying the authored text")
    void createIndexUniqueNullsNotDistinctWithWherePredicateRendersWhereAfterTheClause() {
        IndexMeta index =
                new IndexMeta(
                        List.of("email"),
                        true,
                        "deleted_at IS NULL",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        true);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index));

        assertThat(rendered).hasSize(2);
        assertThat(rendered.getFirst())
                .matches(
                        "CREATE UNIQUE INDEX app_users_ix_[0-9a-f]{8}_u ON app_users \\(email\\) "
                                + "NULLS NOT DISTINCT WHERE deleted_at IS NULL");
        String sql = rendered.getFirst();
        String name = sql.substring("CREATE UNIQUE INDEX ".length(), sql.indexOf(" ON "));
        assertThat(rendered.get(1))
                .isEqualTo("COMMENT ON INDEX " + name + " IS 'deleted_at IS NULL'");
    }

    // Pins DATABASE-POSTGRES-DDL-13, DATABASE-POSTGRES-NAMING-14.
    @Test
    @DisplayName(
            "CreateIndex of an index with the flag explicitly false renders exactly as the plain index "
                    + "did before the flag existed")
    void createIndexWithTheFlagExplicitlyFalseRendersAsBefore() {
        IndexMeta index =
                new IndexMeta(
                        List.of("name", "active"),
                        true,
                        "",
                        IndexMethod.BTREE,
                        GinOperatorClass.JSONB_OPS,
                        false);

        assertThat(DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index)))
                .containsExactly(
                        "CREATE UNIQUE INDEX app_users_ix_name_active_u ON app_users (name, active)");
    }

    // Pins DATABASE-POSTGRES-DDL-14, DATABASE-POSTGRES-NAMING-3.
    @Test
    @DisplayName(
            "CreateIndex with a where predicate renders the WHERE clause and swaps the readable tail "
                    + "for an 8-hex fingerprint, plus a COMMENT ON INDEX carrying the authored "
                    + "where text")
    void createIndexWithWherePredicateUsesFingerprintNameAndRendersWhereClause() {
        IndexMeta index = new IndexMeta(List.of("email"), true, "deleted_at IS NULL");

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index));

        assertThat(rendered).hasSize(2);
        String sql = rendered.getFirst();
        assertThat(sql).startsWith("CREATE UNIQUE INDEX app_users_ix_");
        assertThat(sql).endsWith("_u ON app_users (email) WHERE deleted_at IS NULL");
        // the readable "app_users_ix_email_u" name is NOT used once a `where` predicate is present.
        assertThat(sql).doesNotContain("app_users_ix_email_u");
        String name = sql.substring("CREATE UNIQUE INDEX ".length(), sql.indexOf(" ON "));
        assertThat(rendered.get(1))
                .isEqualTo("COMMENT ON INDEX " + name + " IS 'deleted_at IS NULL'");
    }

    // Pins DATABASE-POSTGRES-DDL-23.
    @Test
    @DisplayName(
            "CreateIndex of a GIN index with the default JSONB_OPS renders USING gin with no operator "
                    + "class and never UNIQUE")
    void createGinIndexWithDefaultOperatorClassRendersUsingGinWithoutOperatorClass() {
        IndexMeta index =
                new IndexMeta(
                        List.of("doc"), false, "", IndexMethod.GIN, GinOperatorClass.JSONB_OPS);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex("app_docs", index));

        assertThat(rendered).hasSize(1);
        assertThat(rendered.getFirst())
                .matches("CREATE INDEX app_docs_ix_[0-9a-f]{8} ON app_docs USING gin \\(doc\\)");
        assertThat(rendered.getFirst()).doesNotContain("jsonb_ops").doesNotContain("UNIQUE");
    }

    // Pins DATABASE-POSTGRES-DDL-23.
    @Test
    @DisplayName(
            "CreateIndex of a GIN index with JSONB_PATH_OPS renders jsonb_path_ops after every column")
    void createGinIndexWithPathOpsRendersOperatorClassOnEveryColumn() {
        IndexMeta single =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);
        IndexMeta multi =
                new IndexMeta(
                        List.of("doc", "extra"),
                        false,
                        "",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);

        assertThat(DIALECT.ddl(new SchemaOperation.CreateIndex("app_docs", single)).getFirst())
                .matches(
                        "CREATE INDEX app_docs_ix_[0-9a-f]{8} ON app_docs USING gin \\(doc jsonb_path_ops\\)");
        assertThat(DIALECT.ddl(new SchemaOperation.CreateIndex("app_docs", multi)).getFirst())
                .matches(
                        "CREATE INDEX app_docs_ix_[0-9a-f]{8} ON app_docs "
                                + "USING gin \\(doc jsonb_path_ops, extra jsonb_path_ops\\)");
    }

    // Pins DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-DDL-14.
    @Test
    @DisplayName(
            "CreateIndex of a partial GIN index renders WHERE after the USING gin part, plus the "
                    + "COMMENT ON INDEX statement, for each operator class")
    void createGinIndexWithWherePredicateRendersWhereAndComment() {
        IndexMeta defaultOps =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "doc IS NOT NULL",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_OPS);
        IndexMeta pathOps =
                new IndexMeta(
                        List.of("doc"),
                        false,
                        "doc IS NOT NULL",
                        IndexMethod.GIN,
                        GinOperatorClass.JSONB_PATH_OPS);

        List<String> renderedDefault =
                DIALECT.ddl(new SchemaOperation.CreateIndex("app_docs", defaultOps));
        List<String> renderedPath =
                DIALECT.ddl(new SchemaOperation.CreateIndex("app_docs", pathOps));

        assertThat(renderedDefault).hasSize(2);
        assertThat(renderedDefault.getFirst())
                .matches(
                        "CREATE INDEX app_docs_ix_[0-9a-f]{8} ON app_docs USING gin \\(doc\\) WHERE doc IS NOT NULL");
        String defaultName =
                renderedDefault
                        .getFirst()
                        .substring(
                                "CREATE INDEX ".length(),
                                renderedDefault.getFirst().indexOf(" ON "));
        assertThat(renderedDefault.get(1))
                .isEqualTo("COMMENT ON INDEX " + defaultName + " IS 'doc IS NOT NULL'");

        assertThat(renderedPath).hasSize(2);
        assertThat(renderedPath.getFirst())
                .matches(
                        "CREATE INDEX app_docs_ix_[0-9a-f]{8} ON app_docs "
                                + "USING gin \\(doc jsonb_path_ops\\) WHERE doc IS NOT NULL");
        String pathName =
                renderedPath
                        .getFirst()
                        .substring(
                                "CREATE INDEX ".length(), renderedPath.getFirst().indexOf(" ON "));
        assertThat(renderedPath.get(1))
                .isEqualTo("COMMENT ON INDEX " + pathName + " IS 'doc IS NOT NULL'");
        assertThat(pathName).isNotEqualTo(defaultName);
    }

    // Pins DATABASE-POSTGRES-DDL-13, DATABASE-POSTGRES-DDL-23.
    @Test
    @DisplayName(
            "CreateIndex of a BTREE index, stated explicitly or defaulted, still renders no USING "
                    + "clause and no operator class")
    void createBtreeIndexStillRendersNoUsingClause() {
        IndexMeta explicitBtree =
                new IndexMeta(
                        List.of("name"), false, "", IndexMethod.BTREE, GinOperatorClass.JSONB_OPS);

        assertThat(DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", explicitBtree)))
                .containsExactly("CREATE INDEX app_users_ix_name ON app_users (name)");
    }

    // Pins DATABASE-POSTGRES-DDL-14.
    @Test
    @DisplayName(
            "CreateIndex's COMMENT ON INDEX statement escapes a single quote in the authored where "
                    + "predicate by doubling it, so an authored predicate like \"status = 'active'\" renders as "
                    + "valid SQL rather than a broken string literal (the SQL "
                    + "string-literal escaping invariant behind this rendering had no test anywhere in the suite)")
    void createIndexCommentEscapesASingleQuoteInTheWherePredicate() {
        IndexMeta index = new IndexMeta(List.of("status"), false, "status = 'active'");

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index));

        assertThat(rendered).hasSize(2);
        String name =
                rendered.getFirst()
                        .substring("CREATE INDEX ".length(), rendered.getFirst().indexOf(" ON "));
        assertThat(rendered.get(1))
                .isEqualTo("COMMENT ON INDEX " + name + " IS 'status = ''active'''");
    }

    // Pins DATABASE-POSTGRES-NAMING-1.
    @Test
    @DisplayName(
            "Index naming is deterministic: the same definition renders the same physical name "
                    + "across independent calls")
    void indexFingerprintNamingIsDeterministicAcrossCalls() {
        IndexMeta index = new IndexMeta(List.of("email"), true, "deleted_at IS NULL");

        String first = DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index)).getFirst();
        String second = DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index)).getFirst();

        assertThat(first).isEqualTo(second);
    }

    // Pins DATABASE-POSTGRES-NAMING-7.
    @Test
    @DisplayName(
            "A readable index name exceeding PostgreSQL's 63-byte identifier limit falls back to "
                    + "the fingerprint tail, staying within the limit")
    void indexNameExceeding63BytesFallsBackToFingerprint() {
        IndexMeta index =
                new IndexMeta(
                        List.of(
                                "a_very_long_column_name_one",
                                "a_very_long_column_name_two",
                                "a_very_long_column_name_three"),
                        false,
                        "");
        String table = "a_reasonably_long_physical_table_name";

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex(table, index));

        assertThat(rendered).hasSize(1);
        String sql = rendered.getFirst();
        String indexName = sql.substring("CREATE INDEX ".length(), sql.indexOf(" ON "));
        assertThat(indexName.length()).isLessThanOrEqualTo(63);
        assertThat(indexName).doesNotContain("a_very_long_column_name_one");
    }

    // Pins DATABASE-POSTGRES-NAMING-10.
    @Test
    @DisplayName(
            "A readable index name whose fallback would itself exceed 63 bytes on a very long table "
                    + "name still stays within the limit — the table part of the fallback is bounded too, not "
                    + "just the readable branch")
    void indexNameFallbackHoldsBoundEvenWithVeryLongTableName() {
        IndexMeta index = new IndexMeta(List.of("email"), false, "");
        String table = "t".repeat(200);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex(table, index));

        String sql = rendered.getFirst();
        String indexName = sql.substring("CREATE INDEX ".length(), sql.indexOf(" ON "));
        assertThat(indexName.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(63);
        assertThat(indexName.length()).isLessThan(table.length());
    }

    // Pins DATABASE-POSTGRES-NAMING-10.
    @Test
    @DisplayName(
            "The fallback table truncation cuts by CODE POINT, never splitting a surrogate pair: a "
                    + "table name ending in a supplementary character (outside the BMP) truncates cleanly, with "
                    + "no unpaired surrogate — never the '?' UTF-8 replacement byte a char-by-char cut would "
                    + "silently substitute")
    void indexNameFallbackTruncationNeverSplitsASurrogatePair() {
        // A long column name pushes the READABLE-name check (table + "_ix_" + column, unrelated to
        // the
        // fallback's own truncation budget below) safely over 63 bytes regardless of table length,
        // so
        // fallback is forced without having to balance the readable-name and truncation-budget
        // arithmetic
        // against each other.
        IndexMeta index = new IndexMeta(List.of("extendedemailaddress"), false, "");
        // fixedBytes for a non-unique index fallback = "_ix_".length() (4) + an 8-hex fingerprint
        // (8) = 12
        // bytes, so tableBudget = 63 - 12 = 51. 50 ASCII 't's (50 bytes) plus one supplementary
        // character
        // (U+1F389, a surrogate pair — 2 UTF-16 chars, 4 UTF-8 bytes) makes the untruncated table
        // part 54
        // bytes: over budget, so truncation must run, and the surrogate pair sits EXACTLY at the
        // cut
        // boundary — a char-by-char (buggy) cut removes only its low surrogate first, leaving a
        // lone high
        // surrogate whose mangled 1-byte UTF-8 encoding (50 + 1 = 51 bytes) would satisfy the
        // budget check
        // and stop right there, baking the corrupted surrogate into the final identifier.
        String table = "t".repeat(50) + "🎉"; // "t"*50 + U+1F389 PARTY POPPER

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex(table, index));

        String sql = rendered.getFirst();
        String indexName = sql.substring("CREATE INDEX ".length(), sql.indexOf(" ON "));
        assertThat(indexName.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(63);
        assertThat(indexName).doesNotContain("?");
        assertThat(indexName.chars().anyMatch(c -> Character.isSurrogate((char) c)))
                .as("the truncated table portion must never end with an unpaired surrogate")
                .isFalse();
    }

    // Pins DATABASE-POSTGRES-NAMING-10.
    @Test
    @DisplayName(
            "The unique-index fallback holds the 63-byte bound too, with the _u suffix accounted "
                    + "for in the truncation budget")
    void indexNameFallbackHoldsBoundForUniqueIndexWithVeryLongTableName() {
        IndexMeta index = new IndexMeta(List.of("email"), true, "");
        String table = "t".repeat(200);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex(table, index));

        String sql = rendered.getFirst();
        String indexName = sql.substring("CREATE UNIQUE INDEX ".length(), sql.indexOf(" ON "));
        assertThat(indexName.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(63);
        assertThat(indexName).endsWith("_u");
    }

    // Pins DATABASE-POSTGRES-NAMING-7.
    @Test
    @DisplayName(
            "Index name length is measured in UTF-8 bytes, not characters: a non-ASCII table name "
                    + "under 63 characters but over 63 bytes still falls back and stays within the byte limit")
    void indexNameMeasuresLengthInUtf8BytesNotCharacters() {
        IndexMeta index = new IndexMeta(List.of("email"), false, "");
        // Each Cyrillic character costs 2 UTF-8 bytes: 40 of them is 49 *characters* once
        // "_ix_email" is
        // appended (well under the 63-character reading a char-based check would use) but 89
        // *bytes* — over the true PostgreSQL limit.
        String table = "т".repeat(40);

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex(table, index));

        String sql = rendered.getFirst();
        String indexName = sql.substring("CREATE INDEX ".length(), sql.indexOf(" ON "));
        assertThat(indexName.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(63);
    }

    // Pins DATABASE-POSTGRES-NAMING-5.
    @Test
    @DisplayName(
            "Index naming is collision-free: a single column name containing '_' and the "
                    + "multi-column split it could be confused with never render the same physical name")
    void indexNameIsCollisionFreeForAmbiguousColumnJoins() {
        IndexMeta singleColumn = new IndexMeta(List.of("user_name"), false, "");
        IndexMeta twoColumns = new IndexMeta(List.of("user", "name"), false, "");

        String singleColumnSql =
                DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", singleColumn)).getFirst();
        String twoColumnsSql =
                DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", twoColumns)).getFirst();

        assertThat(singleColumnSql).isNotEqualTo(twoColumnsSql);
        // the unambiguous multi-column definition still gets the readable name; only the column
        // name
        // that itself contains the join separator is forced into the fingerprint fallback.
        assertThat(twoColumnsSql).contains("app_users_ix_user_name ON");
        assertThat(singleColumnSql).doesNotContain("app_users_ix_user_name ON");
    }

    // Pins DATABASE-POSTGRES-NAMING-6.
    @Test
    @DisplayName(
            "Index naming is collision-free for the _u suffix corner too: a unique index on (a) "
                    + "and a non-unique index on (a, u) — the actual colliding pair, a trailing column literally "
                    + "named 'u' — never render the same physical name")
    void indexNameIsCollisionFreeForSuffixAmbiguousColumns() {
        IndexMeta uniqueA = new IndexMeta(List.of("a"), true, "");
        IndexMeta nonUniqueAU = new IndexMeta(List.of("a", "u"), false, "");

        String uniqueSql = DIALECT.ddl(new SchemaOperation.CreateIndex("t", uniqueA)).getFirst();
        String nonUniqueSql =
                DIALECT.ddl(new SchemaOperation.CreateIndex("t", nonUniqueAU)).getFirst();

        String uniqueName =
                uniqueSql.substring("CREATE UNIQUE INDEX ".length(), uniqueSql.indexOf(" ON "));
        String nonUniqueName =
                nonUniqueSql.substring("CREATE INDEX ".length(), nonUniqueSql.indexOf(" ON "));

        assertThat(uniqueName).isNotEqualTo(nonUniqueName);
        // the unique side keeps the readable name (its own columns don't contain "u"); the
        // non-unique
        // side's trailing "u" column is what makes it collide with the unique index's own "_u"
        // suffix,
        // so that side — and only that side — must be forced into the fingerprint fallback.
        assertThat(uniqueName).isEqualTo("t_ix_a_u");
        assertThat(nonUniqueName).isNotEqualTo("t_ix_a_u");
    }

    // Pins DATABASE-POSTGRES-DDL-6.
    @Test
    @DisplayName("DropIndex drops by the actual physical name")
    void dropIndexDropsByActualName() {
        assertThat(DIALECT.ddl(new SchemaOperation.DropIndex("app_users", "app_users_ix_name")))
                .containsExactly("DROP INDEX app_users_ix_name");
    }

    // Pins DATABASE-POSTGRES-DDL-15, DATABASE-POSTGRES-NAMING-2.
    @Test
    @DisplayName(
            "AddForeignKey adds a deterministically-named constraint referencing the id column, "
                    + "rendering referenceTable() exactly as given — physical-name resolution is the caller's job")
    void addForeignKeyAddsConstraintReferencingIdColumn() {
        // referenceTable() is already the physical name here ("app_users"), matching the contract
        // that
        // SchemaReconciler — not this dialect — applies the table-name prefix before building the
        // operation; the dialect renders whatever physical name it is handed, verbatim.
        AttributeMeta column =
                new AttributeMeta("owner_id", ColumnType.LONG, -1, -1, -1, true, "app_users");

        assertThat(DIALECT.ddl(new SchemaOperation.AddForeignKey("app_orders", column)))
                .containsExactly(
                        "ALTER TABLE app_orders ADD CONSTRAINT app_orders_fk_owner_id FOREIGN KEY "
                                + "(owner_id) REFERENCES app_users (id)");
    }

    // Pins DATABASE-POSTGRES-NAMING-9.
    @Test
    @DisplayName(
            "A foreign-key constraint name exceeding 63 bytes falls back to a fingerprint tail, "
                    + "staying within the limit")
    void addForeignKeyConstraintNameExceeding63BytesFallsBackToFingerprint() {
        AttributeMeta column =
                new AttributeMeta("owner_id", ColumnType.LONG, -1, -1, -1, true, "users");
        String table = "a_very_long_physical_table_name_that_pushes_the_constraint_past_the_limit";

        String sql = DIALECT.ddl(new SchemaOperation.AddForeignKey(table, column)).getFirst();

        String constraintName =
                sql.substring(
                        sql.indexOf("ADD CONSTRAINT ") + "ADD CONSTRAINT ".length(),
                        sql.indexOf(" FOREIGN KEY"));
        assertThat(constraintName.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(63);
        assertThat(constraintName).doesNotContain("owner_id");
    }

    // Pins DATABASE-POSTGRES-NAMING-10.
    @Test
    @DisplayName(
            "The foreign-key-name fallback table truncation also cuts by CODE POINT, never splitting "
                    + "a surrogate pair (foreignKeyName's fallback shares "
                    + "boundedFingerprintName/truncateToUtf8Bytes with indexName's)")
    void foreignKeyNameFallbackTruncationNeverSplitsASurrogatePair() {
        AttributeMeta column =
                new AttributeMeta("owner_id", ColumnType.LONG, -1, -1, -1, true, "users");
        // Same budget arithmetic as indexNameFallbackTruncationNeverSplitsASurrogatePair: "_fk_" (4
        // bytes)
        // + an 8-hex fingerprint (8 bytes) = 12 fixed bytes, tableBudget = 63 - 12 = 51 — so the
        // same
        // 50-ASCII-'t's-plus-one-supplementary-character table again lands the cut exactly on the
        // pair.
        String table = "t".repeat(50) + "🎉"; // "t"*50 + U+1F389 PARTY POPPER

        String sql = DIALECT.ddl(new SchemaOperation.AddForeignKey(table, column)).getFirst();

        String constraintName =
                sql.substring(
                        sql.indexOf("ADD CONSTRAINT ") + "ADD CONSTRAINT ".length(),
                        sql.indexOf(" FOREIGN KEY"));
        assertThat(constraintName.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(63);
        assertThat(constraintName).doesNotContain("?");
        assertThat(constraintName.chars().anyMatch(c -> Character.isSurrogate((char) c)))
                .as("the truncated table portion must never end with an unpaired surrogate")
                .isFalse();
    }

    // Pins DATABASE-POSTGRES-DDL-16.
    @Test
    @DisplayName("AddForeignKey with a null referenceTable fails fast as a contract violation")
    void addForeignKeyWithNullReferenceTableFailsFast() {
        AttributeMeta column =
                new AttributeMeta("owner_id", ColumnType.LONG, -1, -1, -1, true, null);

        assertThatThrownBy(
                        () -> DIALECT.ddl(new SchemaOperation.AddForeignKey("app_orders", column)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("owner_id")
                .hasMessageContaining("app_orders");
    }

    // Pins DATABASE-POSTGRES-DDL-6.
    @Test
    @DisplayName("DropForeignKey drops by the actual constraint name")
    void dropForeignKeyDropsByActualConstraintName() {
        assertThat(
                        DIALECT.ddl(
                                new SchemaOperation.DropForeignKey(
                                        "app_orders", "app_orders_fk_owner_id")))
                .containsExactly("ALTER TABLE app_orders DROP CONSTRAINT app_orders_fk_owner_id");
    }

    // Pins DATABASE-POSTGRES-DDL-6.
    @Test
    @DisplayName("DropTable drops plain — no IF EXISTS, no CASCADE")
    void dropTableDropsPlain() {
        assertThat(DIALECT.ddl(new SchemaOperation.DropTable("app_legacy")))
                .containsExactly("DROP TABLE app_legacy");
    }

    // ------------------------------------------------------------------------------------------------
    // introspect — live-database coverage lives in kekrop-database-it, never here: this
    // suite stays SQL-text-level / no live database (the module doc).
    // ------------------------------------------------------------------------------------------------

    // ------------------------------------------------------------------------------------------------
    // Adversarial coverage: WHERE-tree nesting, In at scale, fingerprint
    // determinism across equal-but-distinct instances, DECIMAL AlterColumnLength, id-only
    // CreateTable,
    // the 63-byte boundary, and the non-unique where-predicate fallback.
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-4.
    @Test
    @DisplayName(
            "countSql(where) correctly parenthesizes a WherePredicate tree nested four levels deep "
                    + "(Not(And(Or(...), Comparison)))")
    void countSqlRendersDeeplyNestedWhereTree() {
        WherePredicate where =
                new WherePredicate.Not(
                        new WherePredicate.And(
                                List.of(
                                        new WherePredicate.Or(
                                                List.of(
                                                        new WherePredicate.Comparison(
                                                                "a", WherePredicate.Operator.EQ, 0),
                                                        new WherePredicate.Not(
                                                                new WherePredicate.IsNull("b")))),
                                        new WherePredicate.Comparison(
                                                "c", WherePredicate.Operator.GT, 1))));

        DmlStatement statement = DIALECT.countSql("app_t", USERS, where);

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT COUNT(*) FROM app_t WHERE NOT (((a = ? OR NOT (b IS NULL)) AND c > ?))");
        assertThat(statement.bindSlots())
                .containsExactly(new BindSlot.WhereValue(0), new BindSlot.WhereValue(1));
    }

    // Pins DATABASE-POSTGRES-WHERE-9.
    @Test
    @DisplayName(
            "WherePredicate.In on a ColumnType with no array mapping renders one placeholder per "
                    + "value index, preserving order, for a value list well beyond the two-entry case already "
                    + "covered")
    void countSqlRendersExpandedInWithManyValues() {
        WherePredicate where =
                new WherePredicate.In(
                        "day", ColumnType.DATE, List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11));

        DmlStatement statement = DIALECT.countSql("app_users", USERS, where);

        assertThat(statement.sql())
                .isEqualTo(
                        "SELECT COUNT(*) FROM app_users WHERE day IN (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        assertThat(statement.bindSlots()).hasSize(12);
        for (int i = 0; i < 12; i++) {
            assertThat(statement.bindSlots().get(i)).isEqualTo(new BindSlot.WhereValue(i));
        }
    }

    // ------------------------------------------------------------------------------------------------
    // KekropCondition.all/none, empty IN, and IN as one array parameter
    // ------------------------------------------------------------------------------------------------

    // Pins DATABASE-POSTGRES-WHERE-5.
    @Test
    @DisplayName("WherePredicate.All renders as the SQL literal TRUE, with no bind slot")
    void allRendersAsTrue() {
        DmlStatement statement = DIALECT.countSql("app_users", USERS, new WherePredicate.All());

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM app_users WHERE TRUE");
        assertThat(statement.bindSlots()).isEmpty();
    }

    // Pins DATABASE-POSTGRES-WHERE-5.
    @Test
    @DisplayName("WherePredicate.None renders as the SQL literal FALSE, with no bind slot")
    void noneRendersAsFalse() {
        DmlStatement statement = DIALECT.countSql("app_users", USERS, new WherePredicate.None());

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM app_users WHERE FALSE");
        assertThat(statement.bindSlots()).isEmpty();
    }

    // Pins DATABASE-POSTGRES-WHERE-6.
    @Test
    @DisplayName(
            "WherePredicate.In with no valueIndexes renders as FALSE regardless of ColumnType, with "
                    + "no bind slot — never invalid SQL, and never a bind slot with nothing to fill it")
    void emptyInRendersAsFalseRegardlessOfColumnType() {
        for (ColumnType type : ColumnType.values()) {
            DmlStatement statement =
                    DIALECT.countSql(
                            "app_users", USERS, new WherePredicate.In("name", type, List.of()));

            assertThat(statement.sql())
                    .as("ColumnType.%s", type)
                    .isEqualTo("SELECT COUNT(*) FROM app_users WHERE FALSE");
            assertThat(statement.bindSlots()).as("ColumnType.%s", type).isEmpty();
        }
    }

    // Pins DATABASE-POSTGRES-WHERE-7.
    @Test
    @DisplayName(
            "WherePredicate.In on a ColumnType with an array mapping renders column = ANY(?) as ONE "
                    + "bind slot, uncapped, regardless of how many values the list carries")
    void inOnArrayMappedColumnTypeRendersAsAnyWithOneArrayBindSlot() {
        WherePredicate where = new WherePredicate.In("id", ColumnType.LONG, List.of(0, 1, 2, 3));

        DmlStatement statement = DIALECT.countSql("app_users", USERS, where);

        assertThat(statement.sql()).isEqualTo("SELECT COUNT(*) FROM app_users WHERE id = ANY(?)");
        assertThat(statement.bindSlots())
                .containsExactly(
                        new BindSlot.WhereArray(List.of(0, 1, 2, 3), ColumnType.LONG, "int8"));
    }

    // Pins DATABASE-POSTGRES-WHERE-8, DATABASE-POSTGRES-WHERE-9.
    @Test
    @DisplayName(
            "every existing ColumnType renders and binds a non-empty IN without error — "
                    + "= ANY(?) for a type with an array mapping, the expanded IN (?, ...) for a type without one "
                    + "(no ColumnType ever fails fast)")
    void everyColumnTypeRendersAndBindsInWithoutError() {
        Map<ColumnType, String> expectedArrayTypeName =
                Map.of(
                        ColumnType.STRING, "varchar",
                        ColumnType.TEXT, "text",
                        ColumnType.INT, "int4",
                        ColumnType.LONG, "int8",
                        ColumnType.BOOL, "bool",
                        ColumnType.DECIMAL, "numeric",
                        ColumnType.ENUM, "varchar");

        for (ColumnType type : ColumnType.values()) {
            WherePredicate where = new WherePredicate.In("col", type, List.of(0, 1));
            DmlStatement statement = DIALECT.countSql("app_t", USERS, where);

            String arrayTypeName = expectedArrayTypeName.get(type);
            if (arrayTypeName != null) {
                assertThat(statement.sql())
                        .as("ColumnType.%s should render = ANY(?)", type)
                        .isEqualTo("SELECT COUNT(*) FROM app_t WHERE col = ANY(?)");
                assertThat(statement.bindSlots())
                        .as("ColumnType.%s should bind one WhereArray slot", type)
                        .containsExactly(
                                new BindSlot.WhereArray(List.of(0, 1), type, arrayTypeName));
            } else {
                // TIMESTAMP/DATE/JSONB: no array mapping — the expanded
                // rendering applies.
                assertThat(statement.sql())
                        .as("ColumnType.%s should keep the expanded IN (?, ...) rendering", type)
                        .isEqualTo("SELECT COUNT(*) FROM app_t WHERE col IN (?, ?)");
                assertThat(statement.bindSlots())
                        .as("ColumnType.%s should bind two WhereValue slots", type)
                        .containsExactly(new BindSlot.WhereValue(0), new BindSlot.WhereValue(1));
            }
        }
    }

    // Pins DATABASE-POSTGRES-NAMING-11.
    @Test
    @DisplayName(
            "Index fingerprint naming is determined by definition content, not object identity: two "
                    + "distinct IndexMeta instances built from equal field values render the identical physical name")
    void indexFingerprintNamingIsDeterministicAcrossEqualButDistinctInstances() {
        IndexMeta indexA = new IndexMeta(List.of("email"), true, "deleted_at IS NULL");
        IndexMeta indexB = new IndexMeta(List.of("email"), true, "deleted_at IS NULL");

        String first = DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", indexA)).getFirst();
        String second =
                DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", indexB)).getFirst();

        assertThat(first).isEqualTo(second);
    }

    // Pins DATABASE-POSTGRES-DDL-8.
    @Test
    @DisplayName(
            "AlterColumnLength renders the full numeric(precision, scale) physical type for a "
                    + "DECIMAL column too — not just STRING's varchar(length), the only shape already covered")
    void alterColumnLengthAltersDecimalPrecisionAndScale() {
        AttributeMeta attribute =
                new AttributeMeta("amount", ColumnType.DECIMAL, -1, 18, 4, true, null);

        assertThat(DIALECT.ddl(new SchemaOperation.AlterColumnLength("app_orders", attribute)))
                .containsExactly("ALTER TABLE app_orders ALTER COLUMN amount TYPE numeric(18, 4)");
    }

    // Pins DATABASE-POSTGRES-DDL-2.
    @Test
    @DisplayName(
            "CreateTable on an id-only entity (zero attributes) emits just the identity id column, "
                    + "with no trailing comma or other malformed column list")
    void createTableForIdOnlyEntityEmitsOnlyIdColumn() {
        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateTable(ID_ONLY));

        assertThat(rendered)
                .containsExactly(
                        "CREATE TABLE id_only (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
    }

    // Pins DATABASE-POSTGRES-NAMING-7.
    @Test
    @DisplayName(
            "An index name of exactly 63 bytes uses the readable form; one byte more forces the "
                    + "fingerprint fallback — the off-by-one boundary of the byte-length check")
    void indexNameBoundaryAtExactly63BytesStaysReadableOneByteMoreFallsBack() {
        String exactColumn = "a".repeat(58); // "t_ix_" (5 bytes) + 58 = 63 bytes exactly
        IndexMeta exactIndex = new IndexMeta(List.of(exactColumn), false, "");

        String exactSql = DIALECT.ddl(new SchemaOperation.CreateIndex("t", exactIndex)).getFirst();
        String exactName = exactSql.substring("CREATE INDEX ".length(), exactSql.indexOf(" ON "));

        assertThat(exactName.getBytes(StandardCharsets.UTF_8).length).isEqualTo(63);
        assertThat(exactName).isEqualTo("t_ix_" + exactColumn);

        String overColumn = "a".repeat(59); // one byte over the limit -> must fall back
        IndexMeta overIndex = new IndexMeta(List.of(overColumn), false, "");

        String overSql = DIALECT.ddl(new SchemaOperation.CreateIndex("t", overIndex)).getFirst();
        String overName = overSql.substring("CREATE INDEX ".length(), overSql.indexOf(" ON "));

        assertThat(overName).isNotEqualTo("t_ix_" + overColumn);
        assertThat(overName.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(63);
    }

    // Pins DATABASE-POSTGRES-NAMING-3, DATABASE-POSTGRES-DDL-14.
    @Test
    @DisplayName(
            "A non-unique CreateIndex with a where predicate also swaps to the fingerprint name — "
                    + "the where-predicate fallback rule is not limited to unique indexes")
    void createIndexNonUniqueWithWherePredicateUsesFingerprintName() {
        IndexMeta index = new IndexMeta(List.of("email"), false, "deleted_at IS NULL");

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateIndex("app_users", index));

        assertThat(rendered).hasSize(2);
        String sql = rendered.getFirst();
        String name = sql.substring("CREATE INDEX ".length(), sql.indexOf(" ON "));
        assertThat(name).isNotEqualTo("app_users_ix_email");
        assertThat(sql).endsWith(" ON app_users (email) WHERE deleted_at IS NULL");
        assertThat(rendered.get(1))
                .isEqualTo("COMMENT ON INDEX " + name + " IS 'deleted_at IS NULL'");
    }

    // ------------------------------------------------------------------------------------------------
    // Deterministic naming is collision-free for every input shape: the two tests below pin that
    // for a table name and a column name that themselves contain the separator token.
    // ------------------------------------------------------------------------------------------------

    @Test
    @DisplayName(
            "index naming stays collision-free when the table name itself contains the \"_ix_\" "
                    + "separator token: a structurally different (table, columns) pair renders a different name")
    void indexNameCollidesWhenTableNameContainsSeparatorToken() {
        IndexMeta indexOnTableWithToken = new IndexMeta(List.of("c"), false, "");
        String tableWithEmbeddedToken = "a_ix_b";

        IndexMeta indexOnPlainTable = new IndexMeta(List.of("b", "ix", "c"), false, "");
        String plainTable = "a";

        String sql1 =
                DIALECT.ddl(
                                new SchemaOperation.CreateIndex(
                                        tableWithEmbeddedToken, indexOnTableWithToken))
                        .getFirst();
        String sql2 =
                DIALECT.ddl(new SchemaOperation.CreateIndex(plainTable, indexOnPlainTable))
                        .getFirst();
        String name1 = sql1.substring("CREATE INDEX ".length(), sql1.indexOf(" ON "));
        String name2 = sql2.substring("CREATE INDEX ".length(), sql2.indexOf(" ON "));

        // Two genuinely different index definitions on different tables must never render the same
        // physical name — CREATE INDEX on the second would collide with the first (or a later
        // DROP/ALTER
        // by name would target the wrong index).
        assertThat(name1).isNotEqualTo(name2);
    }

    @Test
    @DisplayName(
            "foreign-key constraint naming stays collision-free when a column name contains the "
                    + "\"_fk_\" separator token: a different (table, column) pair renders a different name")
    void foreignKeyNameCollidesForColumnContainingSeparatorToken() {
        AttributeMeta columnWithToken =
                new AttributeMeta("user_fk_id", ColumnType.LONG, -1, -1, -1, true, "users");
        String table1 = "orders";

        AttributeMeta plainColumn =
                new AttributeMeta("id", ColumnType.LONG, -1, -1, -1, true, "users");
        String table2 = "orders_fk_user";

        String sql1 =
                DIALECT.ddl(new SchemaOperation.AddForeignKey(table1, columnWithToken)).getFirst();
        String sql2 =
                DIALECT.ddl(new SchemaOperation.AddForeignKey(table2, plainColumn)).getFirst();
        String name1 =
                sql1.substring(
                        sql1.indexOf("ADD CONSTRAINT ") + "ADD CONSTRAINT ".length(),
                        sql1.indexOf(" FOREIGN KEY"));
        String name2 =
                sql2.substring(
                        sql2.indexOf("ADD CONSTRAINT ") + "ADD CONSTRAINT ".length(),
                        sql2.indexOf(" FOREIGN KEY"));

        // Two genuinely different foreign keys on different tables/columns must never render the
        // same
        // physical constraint name.
        assertThat(name1).isNotEqualTo(name2);
    }
}

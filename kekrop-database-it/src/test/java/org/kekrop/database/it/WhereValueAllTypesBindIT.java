package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropQuery;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.crud.TableController;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.JdbcValues;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Task #746 coverage beyond {@link WhereValueTypedBindIT}: a scalar where value of every {@link ColumnType}
 * binds through the same conversion and SQL type an attribute of that type gets, for every scalar
 * comparison operator, for the {@code id} column, and when the leaf sits anywhere inside an {@code
 * and}/{@code or}/{@code not} tree. Each probe runs through both {@code fetch()} and {@code count()}
 * against a real PostgreSQL. Rows a/b/c ascend on every axis, so an operator's expected set is its own
 * discriminator.
 */
@ExtendWith(PostgresItExtension.class)
class WhereValueAllTypesBindIT {

    enum Level {
        LOW,
        MID,
        HIGH
    }

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta TABLE =
            new TableMeta(
                    "where_all_types_probe",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 50, -1, -1, false, null),
                            new AttributeMeta("note", ColumnType.TEXT, -1, -1, -1, false, null),
                            new AttributeMeta("rank", ColumnType.INT, -1, -1, -1, false, null),
                            new AttributeMeta("big", ColumnType.LONG, -1, -1, -1, false, null),
                            new AttributeMeta("flag", ColumnType.BOOL, -1, -1, -1, false, null),
                            new AttributeMeta("amount", ColumnType.DECIMAL, -1, 10, 2, false, null),
                            new AttributeMeta("at", ColumnType.TIMESTAMP, -1, -1, -1, false, null),
                            // enumClass is supplied for the same reason ColumnTypeWriteRoundTripIT
                            // supplies it.
                            new AttributeMeta(
                                    "level",
                                    ColumnType.ENUM,
                                    255,
                                    -1,
                                    -1,
                                    false,
                                    null,
                                    Level.class)),
                    List.of());

    private static final Instant T_A = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant T_B = Instant.parse("2026-02-01T00:00:00Z");
    private static final Instant T_C = Instant.parse("2026-03-01T00:00:00Z");

    private static CrudExecutor executor;
    private static TableController<ProbeEntity> controller;
    private static long idOfB;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        EntityRegistry.register(ProbeEntity.class, TABLE);
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeAccess());
        EntityRegistry.registerFieldNames(
                ProbeEntity.class,
                Map.of(
                        "label", "label", "note", "note", "rank", "rank", "big", "big", "flag",
                        "flag", "amount", "amount", "at", "at", "level", "level"));
        executor = new CrudExecutor(DIALECT, new TransactionContext(new ItDataSource()), "");
        controller = new TableController<>(ProbeEntity.class, executor);
    }

    @BeforeEach
    void recreateTableAndSeedRows(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(TABLE))) {
                statement.execute(ddl);
            }
        }
        executor.save(row("a", "na", 1, 10_000_000_000L, true, "1.00", T_A, Level.LOW));
        ProbeEntity b = row("b", "nb", 2, 20_000_000_000L, false, "2.50", T_B, Level.MID);
        executor.save(b);
        idOfB = b.requireId();
        executor.save(row("c", "nc", 3, 30_000_000_000L, true, "3.00", T_C, Level.HIGH));
    }

    private static void assertMatches(
            @NotNull KekropCondition condition, @NotNull String... labels) {
        KekropQuery<ProbeEntity> query = controller.where(condition);
        assertThat(query.fetch()).extracting(e -> e.label).containsExactlyInAnyOrder(labels);
        assertThat(query.count()).isEqualTo(labels.length);
    }

    // ---- every scalar operator on TIMESTAMP ----

    @Test
    void timestampEq() {
        assertMatches(KekropCondition.field("at").eq(T_B), "b");
    }

    @Test
    void timestampNe() {
        assertMatches(KekropCondition.field("at").notEq(T_B), "a", "c");
    }

    @Test
    void timestampLte() {
        assertMatches(KekropCondition.field("at").lte(T_B), "a", "b");
    }

    @Test
    void timestampGt() {
        assertMatches(KekropCondition.field("at").gt(T_B), "c");
    }

    // ---- one comparison per remaining ColumnType ----

    @Test
    void idEqBindsAsLong() {
        assertMatches(KekropCondition.field("id").eq(idOfB), "b");
    }

    @Test
    void enumEqBindsAsItsName() {
        assertMatches(KekropCondition.field("level").eq(Level.MID), "b");
    }

    @Test
    void enumNeBindsAsItsName() {
        assertMatches(KekropCondition.field("level").notEq(Level.MID), "a", "c");
    }

    @Test
    void longGtBeyondIntRange() {
        assertMatches(KekropCondition.field("big").gt(10_000_000_000L), "b", "c");
    }

    @Test
    void boolEq() {
        assertMatches(KekropCondition.field("flag").eq(false), "b");
    }

    @Test
    void decimalGt() {
        assertMatches(KekropCondition.field("amount").gt(new BigDecimal("2.00")), "b", "c");
    }

    @Test
    void textEq() {
        assertMatches(KekropCondition.field("note").eq("nb"), "b");
    }

    @Test
    void intLte() {
        assertMatches(KekropCondition.field("rank").lte(2), "a", "b");
    }

    // ---- trees: the owning leaf is not the first one ----

    @Test
    void andWithTimestampLeafAfterAnotherLeaf() {
        assertMatches(
                KekropCondition.and(
                        KekropCondition.field("rank").gt(1), KekropCondition.field("at").lt(T_C)),
                "b");
    }

    @Test
    void orWithTimestampLeafAfterAnotherLeaf() {
        assertMatches(
                KekropCondition.or(
                        KekropCondition.field("label").eq("a"),
                        KekropCondition.field("at").gte(T_C)),
                "a",
                "c");
    }

    @Test
    void notAroundTimestampLeaf() {
        assertMatches(KekropCondition.not(KekropCondition.field("at").lt(T_B)), "b", "c");
    }

    @Test
    void timestampInInsideAndAfterAnotherLeaf() {
        assertMatches(
                KekropCondition.and(
                        KekropCondition.field("level").eq(Level.HIGH),
                        KekropCondition.field("at").in(T_A, T_C)),
                "c");
    }

    @Test
    void nestedTreeMixingEnumAndTimestampLeaves() {
        assertMatches(
                KekropCondition.or(
                        KekropCondition.not(KekropCondition.field("level").eq(Level.LOW)),
                        KekropCondition.and(
                                KekropCondition.field("rank").eq(1),
                                KekropCondition.field("at").eq(T_A))),
                "a",
                "b",
                "c");
    }

    private static @NotNull ProbeEntity row(
            @NotNull String label,
            @NotNull String note,
            int rank,
            long big,
            boolean flag,
            @NotNull String amount,
            @NotNull Instant at,
            @NotNull Level level) {
        ProbeEntity entity = new ProbeEntity();
        entity.label = label;
        entity.note = note;
        entity.rank = rank;
        entity.big = big;
        entity.flag = flag;
        entity.amount = new BigDecimal(amount);
        entity.at = at;
        entity.level = level;
        return entity;
    }

    static final class ProbeEntity implements KekropEntity {
        private @Nullable Long id;
        @Nullable String label;
        @Nullable String note;
        @Nullable Integer rank;
        @Nullable Long big;
        @Nullable Boolean flag;
        @Nullable BigDecimal amount;
        @Nullable Instant at;
        @Nullable Level level;

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    private static final class ProbeAccess implements EntityAccess<ProbeEntity> {

        @Override
        public @Nullable Object attributeValue(
                @NotNull ProbeEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "label" -> entity.label;
                case "note" -> entity.note;
                case "rank" -> entity.rank;
                case "big" -> entity.big;
                case "flag" -> entity.flag;
                case "amount" -> entity.amount;
                case "at" -> entity.at;
                case "level" -> entity.level;
                default ->
                        throw new IllegalStateException(
                                "no mapping for attribute '" + attributeName + "'");
            };
        }

        @Override
        public void writeId(@NotNull ProbeEntity entity, long id) {
            entity.id = id;
        }

        @Override
        public @Nullable Long versionValue(@NotNull ProbeEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull ProbeEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public @NotNull ProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            ProbeEntity entity = new ProbeEntity();
            entity.id = row.getLong("id");
            entity.label = JdbcValues.string(row, "label");
            entity.note = JdbcValues.string(row, "note");
            entity.rank = JdbcValues.integer(row, "rank");
            entity.big = JdbcValues.longValue(row, "big");
            entity.flag = JdbcValues.booleanValue(row, "flag");
            entity.amount = JdbcValues.decimal(row, "amount");
            entity.at = JdbcValues.instant(row, "at");
            entity.level = JdbcValues.enumValue(row, "level", Level.class);
            return entity;
        }
    }
}

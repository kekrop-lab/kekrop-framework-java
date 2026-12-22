package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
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
 * Reproduction for Task #746 (Issue #744): a scalar where-condition value must bind with its column's SQL
 * type. {@code CrudExecutor.bindSlots} binds a {@code BindSlot.WhereValue} through the untyped {@code
 * setObject}, so PgJDBC cannot infer a SQL type for the {@link Instant} behind {@link ColumnType#TIMESTAMP}
 * and every filter on such a column throws on PostgreSQL.
 *
 * <p>Each probe drives the public {@link TableController} {@code where(...)} path, through both terminals
 * ({@code fetch()} and {@code count()}), against a real PostgreSQL. Expected failure on the unfixed code: a
 * {@code KekropDatabaseException} wrapping PgJDBC's "Can't infer the SQL type to use for an instance of
 * java.time.Instant". The STRING/INT controls (green before and after the fix) show the harness itself works.
 *
 * <p>The entity and its {@link EntityAccess} are hand-written nested types standing in for handler output,
 * the same idiom {@link ColumnTypeWriteRoundTripIT} uses.
 */
@ExtendWith(PostgresItExtension.class)
class WhereValueTypedBindIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta TABLE =
            new TableMeta(
                    "where_typed_bind_probe",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 50, -1, -1, false, null),
                            new AttributeMeta("rank", ColumnType.INT, -1, -1, -1, false, null),
                            new AttributeMeta(
                                    "occurred_at", ColumnType.TIMESTAMP, -1, -1, -1, false, null),
                            new AttributeMeta("day", ColumnType.DATE, -1, -1, -1, false, null)),
                    List.of());

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);
    private static final Instant PAST_1 = NOW.minus(3, ChronoUnit.DAYS);
    private static final Instant PAST_2 = NOW.minus(2, ChronoUnit.DAYS);
    private static final Instant FUTURE_1 = NOW.plus(2, ChronoUnit.DAYS);
    private static final Instant FUTURE_2 = NOW.plus(3, ChronoUnit.DAYS);

    private static final LocalDate TODAY = LocalDate.of(2026, 8, 17);

    private static CrudExecutor executor;
    private static TableController<ProbeEntity> controller;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        EntityRegistry.register(ProbeEntity.class, TABLE);
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeAccess());
        EntityRegistry.registerFieldNames(
                ProbeEntity.class,
                Map.of(
                        "label",
                        "label",
                        "rank",
                        "rank",
                        "occurredAt",
                        "occurred_at",
                        "day",
                        "day"));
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
        // Two past and two future rows on both the instant and the date axis; ranks 1..4 in the
        // same order.
        executor.save(row("past-1", 1, PAST_1, TODAY.minusDays(3)));
        executor.save(row("past-2", 2, PAST_2, TODAY.minusDays(2)));
        executor.save(row("future-1", 3, FUTURE_1, TODAY.plusDays(2)));
        executor.save(row("future-2", 4, FUTURE_2, TODAY.plusDays(3)));
    }

    @Test
    void timestampLtInstantFetchReturnsExactlyThePastRows() {
        List<ProbeEntity> found =
                controller.where(KekropCondition.field("occurredAt").lt(NOW)).fetch();

        assertThat(found)
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("past-1", "past-2");
    }

    @Test
    void timestampLtInstantCountReturnsExactlyThePastRows() {
        long count = controller.where(KekropCondition.field("occurredAt").lt(NOW)).count();

        assertThat(count).isEqualTo(2);
    }

    @Test
    void timestampGteInstantFetchReturnsExactlyTheFutureRows() {
        List<ProbeEntity> found =
                controller.where(KekropCondition.field("occurredAt").gte(FUTURE_1)).fetch();

        assertThat(found)
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("future-1", "future-2");
    }

    @Test
    void timestampGteInstantCountReturnsExactlyTheFutureRows() {
        long count = controller.where(KekropCondition.field("occurredAt").gte(FUTURE_1)).count();

        assertThat(count).isEqualTo(2);
    }

    @Test
    void timestampInInstantsFetchReturnsExactlyTheListedRows() {
        List<ProbeEntity> found =
                controller.where(KekropCondition.field("occurredAt").in(PAST_1, FUTURE_2)).fetch();

        assertThat(found)
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("past-1", "future-2");
    }

    @Test
    void timestampInInstantsCountReturnsExactlyTheListedRows() {
        long count =
                controller.where(KekropCondition.field("occurredAt").in(PAST_1, FUTURE_2)).count();

        assertThat(count).isEqualTo(2);
    }

    @Test
    void dateLtLocalDateFetchReturnsExactlyThePastRows() {
        List<ProbeEntity> found = controller.where(KekropCondition.field("day").lt(TODAY)).fetch();

        assertThat(found)
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("past-1", "past-2");
    }

    @Test
    void dateLtLocalDateCountReturnsExactlyThePastRows() {
        long count = controller.where(KekropCondition.field("day").lt(TODAY)).count();

        assertThat(count).isEqualTo(2);
    }

    // ---- Controls: green before and after the fix. ----

    @Test
    void controlStringEqFetchAndCountReturnTheMatchingRow() {
        KekropQuery<ProbeEntity> query =
                controller.where(KekropCondition.field("label").eq("past-2"));

        assertThat(query.fetch()).extracting(ProbeEntity::label).containsExactly("past-2");
        assertThat(query.count()).isEqualTo(1);
    }

    @Test
    void controlIntGtFetchAndCountReturnTheMatchingRows() {
        KekropQuery<ProbeEntity> query = controller.where(KekropCondition.field("rank").gt(2));

        assertThat(query.fetch())
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("future-1", "future-2");
        assertThat(query.count()).isEqualTo(2);
    }

    private static @NotNull ProbeEntity row(
            @NotNull String label, int rank, @NotNull Instant occurredAt, @NotNull LocalDate day) {
        ProbeEntity entity = new ProbeEntity();
        entity.label = label;
        entity.rank = rank;
        entity.occurredAt = occurredAt;
        entity.day = day;
        return entity;
    }

    static final class ProbeEntity implements KekropEntity {
        private @Nullable Long id;
        @Nullable String label;
        @Nullable Integer rank;
        @Nullable Instant occurredAt;
        @Nullable LocalDate day;

        @Override
        public @Nullable Long id() {
            return id;
        }

        @Nullable
        String label() {
            return label;
        }
    }

    private static final class ProbeAccess implements EntityAccess<ProbeEntity> {

        @Override
        public @Nullable Object attributeValue(
                @NotNull ProbeEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "label" -> entity.label;
                case "rank" -> entity.rank;
                case "occurred_at" -> entity.occurredAt;
                case "day" -> entity.day;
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
            entity.rank = JdbcValues.integer(row, "rank");
            entity.occurredAt = JdbcValues.instant(row, "occurred_at");
            entity.day = JdbcValues.date(row, "day");
            return entity;
        }
    }
}

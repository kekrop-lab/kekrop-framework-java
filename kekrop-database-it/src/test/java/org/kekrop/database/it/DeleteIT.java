package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.crud.TableController;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * {@code table.where(condition).delete()} against a real PostgreSQL: the one-statement shape of
 * {@link DeleteItEntity.Plain} (no row is read), the batched read-hook-delete shape of
 * {@link DeleteItEntity.Hooked} over more than one batch, the refusals, and the all-or-nothing rule with and
 * without an outer transaction.
 */
@ExtendWith(PostgresItExtension.class)
class DeleteIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta PLAIN_TABLE = table("delete_it");
    private static final TableMeta HOOKED_TABLE = table("delete_it_hooked");

    /** More than two batches of the executor's fixed batch size of 500, so the hooked path runs three. */
    private static final int MATCHING_ROWS = 1100;

    private static TransactionContext transactions;
    private static DeleteItAccess<DeleteItEntity.Plain> plainAccess;
    private static DeleteItAccess<DeleteItEntity.Hooked> hookedAccess;
    private static CrudExecutor executor;
    private static TableController<DeleteItEntity.Plain> plain;
    private static TableController<DeleteItEntity.Hooked> hooked;

    private static @NotNull TableMeta table(@NotNull String name) {
        List<AttributeMeta> attributes =
                List.of(
                        new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null),
                        new AttributeMeta("code", ColumnType.STRING, 64, -1, -1, true, null),
                        new AttributeMeta(
                                "expires_at", ColumnType.TIMESTAMP, -1, -1, -1, true, null));
        return new TableMeta(name, SchemaMode.MANAGED, attributes, List.of());
    }

    @BeforeAll
    static void registerEntities() {
        Map<String, String> fields = Map.of("code", "code", "expiresAt", "expires_at");
        plainAccess = new DeleteItAccess<>(DeleteItEntity.Plain::new, false);
        hookedAccess = new DeleteItAccess<>(DeleteItEntity.Hooked::new, true);
        EntityRegistry.register(DeleteItEntity.Plain.class, PLAIN_TABLE);
        EntityRegistry.registerAccess(DeleteItEntity.Plain.class, plainAccess);
        EntityRegistry.registerFieldNames(DeleteItEntity.Plain.class, fields);
        EntityRegistry.register(DeleteItEntity.Hooked.class, HOOKED_TABLE);
        EntityRegistry.registerAccess(DeleteItEntity.Hooked.class, hookedAccess);
        EntityRegistry.registerFieldNames(DeleteItEntity.Hooked.class, fields);
        transactions = new TransactionContext(new ItDataSource());
        executor = new CrudExecutor(DIALECT, transactions, "");
        plain = new TableController<>(DeleteItEntity.Plain.class, executor);
        hooked = new TableController<>(DeleteItEntity.Hooked.class, executor);
    }

    @BeforeEach
    void createTables(@NotNull Connection connection) throws SQLException {
        DeleteItEntity.Hooked.reset();
        plainAccess.materialized.set(0);
        hookedAccess.materialized.set(0);
        try (Statement statement = connection.createStatement()) {
            for (TableMeta table : List.of(PLAIN_TABLE, HOOKED_TABLE)) {
                for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(table))) {
                    statement.execute(ddl);
                }
            }
        }
    }

    // ------------------------------------------------------------ one statement

    // Pins DATABASE-QUERY-20, DATABASE-CORE-DELETE-1, DATABASE-CORE-WHERE-15.
    @Test
    void aHooklessEntityDeletesTheRowsMatchingATimestampConditionAndKeepsTheOthers() {
        Instant now = Instant.now();
        seed(plain, DeleteItEntity.Plain::new, 3, "past", now.minus(Duration.ofDays(1)));
        seed(plain, DeleteItEntity.Plain::new, 2, "future", now.plus(Duration.ofDays(1)));

        long deleted = plain.where(KekropCondition.field("expiresAt").lt(now)).delete();

        assertThat(deleted).isEqualTo(3);
        assertThat(plain.count()).isEqualTo(2);
        assertThat(plain.fetch()).allSatisfy(row -> assertThat(row.code()).startsWith("future"));
    }

    // Pins DATABASE-CORE-DELETE-1, DATABASE-QUERY-22, DATABASE-POSTGRES-DML-13.
    @Test
    void aHooklessEntityIsDeletedWithoutReadingOrMaterializingAnyRow() {
        seed(plain, DeleteItEntity.Plain::new, 10, "row", Instant.now());
        int materializedBySeeding = plainAccess.materialized.get();

        long deleted = plain.where(KekropCondition.all()).delete();

        assertThat(deleted).isEqualTo(10);
        assertThat(plain.count()).isZero();
        // The one DELETE statement reads no row, so no entity was built for it.
        assertThat(plainAccess.materialized.get()).isEqualTo(materializedBySeeding);
    }

    // Pins DATABASE-QUERY-20, DATABASE-CORE-WHERE-15.
    @Test
    void whereNoneMatchesNoRowAndDeletesNothing() {
        seed(plain, DeleteItEntity.Plain::new, 4, "row", Instant.now());

        assertThat(plain.where(KekropCondition.none()).delete()).isZero();

        assertThat(plain.count()).isEqualTo(4);
    }

    // Pins DATABASE-QUERY-24.
    @Test
    void theVersionColumnIsNotCheckedOnAHooklessEntity() throws SQLException {
        seed(plain, DeleteItEntity.Plain::new, 3, "row", Instant.now());
        setEveryVersionTo(PLAIN_TABLE.name(), 99);

        assertThat(plain.where(KekropCondition.all()).delete()).isEqualTo(3);

        assertThat(plain.count()).isZero();
    }

    // Pins DATABASE-QUERY-24.
    @Test
    void theVersionColumnIsNotCheckedOnAHookedEntity() throws SQLException {
        seed(hooked, DeleteItEntity.Hooked::new, 3, "row", Instant.now());
        setEveryVersionTo(HOOKED_TABLE.name(), 99);

        assertThat(hooked.where(KekropCondition.all()).delete()).isEqualTo(3);

        assertThat(hooked.count()).isZero();
    }

    // ----------------------------------------------------------------- refusals

    // Pins DATABASE-QUERY-21.
    @Test
    void deleteWithoutWhereIsRefusedAndTheRowCountIsUnchanged() {
        refusedAndUnchanged(plain, DeleteItEntity.Plain::new, Refusal.NO_WHERE);
        refusedAndUnchanged(hooked, DeleteItEntity.Hooked::new, Refusal.NO_WHERE);
    }

    // Pins DATABASE-QUERY-21.
    @Test
    void deleteWithPageInTheChainIsRefusedAndTheRowCountIsUnchanged() {
        refusedAndUnchanged(plain, DeleteItEntity.Plain::new, Refusal.PAGE);
        refusedAndUnchanged(hooked, DeleteItEntity.Hooked::new, Refusal.PAGE);
    }

    // Pins DATABASE-QUERY-21.
    @Test
    void deleteWithSortedByInTheChainIsRefusedAndTheRowCountIsUnchanged() {
        refusedAndUnchanged(plain, DeleteItEntity.Plain::new, Refusal.SORTED_BY);
        refusedAndUnchanged(hooked, DeleteItEntity.Hooked::new, Refusal.SORTED_BY);
    }

    private enum Refusal {
        NO_WHERE,
        PAGE,
        SORTED_BY
    }

    private <E extends DeleteItEntity> void refusedAndUnchanged(
            TableController<E> table, Supplier<E> factory, Refusal chain) {
        seed(table, factory, 5, "row", Instant.now());
        DeleteItEntity.Hooked.HOOKED_IDS.clear();

        assertThatThrownBy(
                        () -> {
                            switch (chain) {
                                case NO_WHERE -> table.delete();
                                case PAGE -> table.where(KekropCondition.all()).page(0, 2).delete();
                                case SORTED_BY ->
                                        table.where(KekropCondition.all())
                                                .sortedBy("code")
                                                .delete();
                            }
                        })
                .isInstanceOf(KekropDatabaseException.class);

        assertThat(table.count()).isEqualTo(5);
        // Refused before any row is read, so no hook ran either.
        assertThat(DeleteItEntity.Hooked.HOOKED_IDS).isEmpty();
    }

    // ------------------------------------------------------------ batched hooks

    // Pins DATABASE-QUERY-22, DATABASE-CORE-DELETE-2, DATABASE-CORE-DELETE-5.
    @Test
    void aHookedEntityRunsTheHookOncePerDeletedRowAcrossSeveralBatches() {
        Instant now = Instant.now();
        seed(
                hooked,
                DeleteItEntity.Hooked::new,
                MATCHING_ROWS,
                "past",
                now.minus(Duration.ofDays(1)));
        seed(hooked, DeleteItEntity.Hooked::new, 7, "future", now.plus(Duration.ofDays(1)));
        Set<Long> matchingIds = new HashSet<>();
        hooked.where(KekropCondition.field("expiresAt").lt(now))
                .fetch()
                .forEach(row -> matchingIds.add(row.id()));
        assertThat(matchingIds).hasSize(MATCHING_ROWS);

        long deleted = hooked.where(KekropCondition.field("expiresAt").lt(now)).delete();

        assertThat(deleted).isEqualTo(MATCHING_ROWS);
        assertThat(DeleteItEntity.Hooked.CALLS.get()).isEqualTo(MATCHING_ROWS);
        // Once per row: as many distinct ids as calls, and exactly the matching ones.
        assertThat(DeleteItEntity.Hooked.HOOKED_IDS)
                .hasSize(MATCHING_ROWS)
                .containsExactlyInAnyOrderElementsOf(matchingIds);
        assertThat(hooked.count()).isEqualTo(7);
        assertThat(hooked.fetch()).allSatisfy(row -> assertThat(row.code()).startsWith("future"));
    }

    // Pins DATABASE-CORE-DELETE-3.
    @Test
    void theBatchedDeleteHoldsNoEntityOfAnEarlierBatchWhileALaterOneIsHooked() {
        seed(hooked, DeleteItEntity.Hooked::new, MATCHING_ROWS, "row", Instant.now());
        AtomicReference<WeakReference<DeleteItEntity.Hooked>> firstBatchEntity =
                new AtomicReference<>();
        AtomicReference<Boolean> firstBatchEntityCollected = new AtomicReference<>();
        // Call 1 is the first row of batch one, call 1001 the first row of batch three: by then the
        // executor
        // must have dropped every reference to batch one.
        DeleteItEntity.Hooked.probe =
                (call, entity) -> {
                    if (call == 1) {
                        firstBatchEntity.set(new WeakReference<>(entity));
                    } else if (call == 1001) {
                        firstBatchEntityCollected.set(collected(firstBatchEntity.get()));
                    }
                };

        assertThat(hooked.where(KekropCondition.all()).delete()).isEqualTo(MATCHING_ROWS);

        assertThat(firstBatchEntityCollected.get())
                .as(
                        "the entity of the first batch was garbage collectable while the third batch was hooked")
                .isTrue();
    }

    /** Asks for garbage collections for up to about two seconds; {@code true} once the referent is gone. */
    private static boolean collected(WeakReference<?> reference) {
        for (int attempt = 0; attempt < 20; attempt++) {
            System.gc();
            if (reference.get() == null) {
                return true;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    // Pins DATABASE-CORE-DELETE-2, DATABASE-CORE-DIALECT-28, DATABASE-POSTGRES-DML-14.
    @Test
    void theBatchLocksOnlyTheRowsItReturns() {
        seed(hooked, DeleteItEntity.Hooked::new, MATCHING_ROWS, "row", Instant.now());
        List<Long> ids =
                hooked.where(KekropCondition.all()).fetch().stream()
                        .map(DeleteItEntity::requireId)
                        .sorted()
                        .toList();
        long inFirstBatch = ids.getFirst();
        long beyondFirstBatch = ids.getLast();
        AtomicReference<String> firstBatchRowProbe = new AtomicReference<>();
        AtomicReference<String> laterRowProbe = new AtomicReference<>();
        // While the first batch is held (call 1 runs after it was read and locked), a second
        // connection
        // tries to lock a row of that batch and a row far beyond it, without waiting.
        DeleteItEntity.Hooked.probe =
                (call, entity) -> {
                    if (call == 1) {
                        firstBatchRowProbe.set(tryLockNoWait(inFirstBatch));
                        laterRowProbe.set(tryLockNoWait(beyondFirstBatch));
                    }
                };

        assertThat(hooked.where(KekropCondition.all()).delete()).isEqualTo(MATCHING_ROWS);

        // 55P03 is lock_not_available; "locked" means the NOWAIT lock was granted.
        assertThat(firstBatchRowProbe.get()).as("a row of the held batch").isEqualTo("55P03");
        assertThat(laterRowProbe.get())
                .as("a matching row beyond the first batch")
                .isEqualTo("locked");
    }

    private static String tryLockNoWait(long id) {
        try (Connection connection = new ItDataSource().getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute(
                    "SELECT id FROM "
                            + HOOKED_TABLE.name()
                            + " WHERE id = "
                            + id
                            + " FOR UPDATE NOWAIT");
            return "locked";
        } catch (SQLException e) {
            return e.getSQLState();
        }
    }

    // Pins DATABASE-QUERY-23, DATABASE-CORE-DELETE-5.
    @Test
    void aHookThrowingInTheSecondBatchRollsBackEveryRowWithoutAnOuterTransaction() {
        seed(hooked, DeleteItEntity.Hooked::new, MATCHING_ROWS, "row", Instant.now());
        // Call 501 is the first row of the second batch: the first batch is already deleted by
        // then.
        DeleteItEntity.Hooked.failOnCall = 501;

        assertThatThrownBy(() -> hooked.where(KekropCondition.all()).delete())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("on call 501");

        assertThat(DeleteItEntity.Hooked.CALLS.get()).isEqualTo(501);
        assertThat(hooked.count()).isEqualTo(MATCHING_ROWS);
    }

    // Pins DATABASE-QUERY-23, DATABASE-CORE-DELETE-5.
    @Test
    void aHookThrowingInTheSecondBatchRollsBackEveryRowInTheCallersTransaction() {
        seed(hooked, DeleteItEntity.Hooked::new, MATCHING_ROWS, "row", Instant.now());
        DeleteItEntity.Hooked.failOnCall = 501;

        assertThatThrownBy(() ->
                        transactions.transaction(
                                () -> hooked.where(KekropCondition.all()).delete()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("on call 501");

        assertThat(hooked.count()).isEqualTo(MATCHING_ROWS);
    }

    // Pins DATABASE-CORE-DELETE-5.
    @Test
    void aHookedDeleteInTheCallersTransactionCommitsWithTheCallersTransaction() {
        seed(hooked, DeleteItEntity.Hooked::new, MATCHING_ROWS, "row", Instant.now());

        Long deleted =
                transactions.transaction(() -> {
                    long count = hooked.where(KekropCondition.all()).delete();
                    // Visible inside the transaction that deleted it, which has not committed yet.
                    assertThat(hooked.count()).isZero();
                    return count;
                });

        assertThat(deleted).isEqualTo(MATCHING_ROWS);
        assertThat(hooked.count()).isZero();
    }

    // ------------------------------------------------------------------ helpers

    /** Inserts {@code rows} rows in one transaction, each coded {@code <prefix>-<n>}. */
    private <E extends DeleteItEntity> void seed(
            TableController<E> table,
            Supplier<E> factory,
            int rows,
            String prefix,
            Instant expiresAt) {
        transactions.transaction(() -> {
            for (int n = 0; n < rows; n++) {
                E entity = factory.get();
                entity.setCode(prefix + "-" + n);
                entity.setExpiresAt(expiresAt);
                executor.save(entity);
            }
            return null;
        });
        assertThat(table.count()).isGreaterThanOrEqualTo(rows);
    }

    private void setEveryVersionTo(String physicalTable, long version) throws SQLException {
        try (Connection connection = new ItDataSource().getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE " + physicalTable + " SET version = " + version);
        }
    }
}

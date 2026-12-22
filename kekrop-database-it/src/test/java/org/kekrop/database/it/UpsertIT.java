package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.crud.TableController;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * {@code table.upsert(entity).onConflict(...).ignore()/replace()} against a real PostgreSQL: both
 * execution shapes (the single {@code INSERT ... ON CONFLICT} statement of {@link UpsertItEntity.Plain}
 * and the lock-then-write shape of {@link UpsertItEntity.Hooked}), the framework columns, the key
 * validation, the hooks, and the concurrency case that motivated the feature: a first insert of the same
 * key from two transactions that also write other rows must leave both transactions committable.
 */
@ExtendWith(PostgresItExtension.class)
class UpsertIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta PLAIN_TABLE = table("upsert_it");
    private static final TableMeta HOOKED_TABLE = table("upsert_it_hooked");

    private static TransactionContext transactions;
    private static CrudExecutor executor;
    private static TableController<UpsertItEntity.Plain> plain;
    private static TableController<UpsertItEntity.Hooked> hooked;

    private static @NotNull TableMeta table(@NotNull String name) {
        List<AttributeMeta> attributes =
                List.of(
                        new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null),
                        new AttributeMeta(
                                "created_at",
                                ColumnType.TIMESTAMP,
                                -1,
                                -1,
                                -1,
                                true,
                                null,
                                true,
                                false),
                        new AttributeMeta(
                                "updated_at",
                                ColumnType.TIMESTAMP,
                                -1,
                                -1,
                                -1,
                                true,
                                null,
                                false,
                                true),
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
                                null),
                        new AttributeMeta("code", ColumnType.STRING, 64, -1, -1, true, null),
                        new AttributeMeta("region", ColumnType.STRING, 64, -1, -1, false, null),
                        new AttributeMeta("label", ColumnType.STRING, 255, -1, -1, false, null),
                        new AttributeMeta("qty", ColumnType.INT, -1, -1, -1, false, null),
                        new AttributeMeta("slot", ColumnType.INT, -1, -1, -1, false, null));
        List<IndexMeta> indexes =
                List.of(
                        new IndexMeta(List.of("code"), true, ""),
                        new IndexMeta(List.of("region", "qty"), true, ""),
                        new IndexMeta(List.of("slot"), true, "slot IS NOT NULL"),
                        new IndexMeta(List.of("label"), false, ""));
        return new TableMeta(name, SchemaMode.MANAGED, attributes, indexes);
    }

    @BeforeAll
    static void registerEntities() {
        var fields =
                java.util.Map.of(
                        "code", "code", "region", "region", "label", "label", "qty", "qty", "slot",
                        "slot");
        EntityRegistry.register(UpsertItEntity.Plain.class, PLAIN_TABLE);
        EntityRegistry.registerAccess(
                UpsertItEntity.Plain.class, new UpsertItAccess<>(UpsertItEntity.Plain::new, false));
        EntityRegistry.registerFieldNames(UpsertItEntity.Plain.class, fields);
        EntityRegistry.register(UpsertItEntity.Hooked.class, HOOKED_TABLE);
        EntityRegistry.registerAccess(
                UpsertItEntity.Hooked.class,
                new UpsertItAccess<>(UpsertItEntity.Hooked::new, true));
        EntityRegistry.registerFieldNames(UpsertItEntity.Hooked.class, fields);
        transactions = new TransactionContext(new ItDataSource());
        executor = new CrudExecutor(DIALECT, transactions, "");
        plain = new TableController<>(UpsertItEntity.Plain.class, executor);
        hooked = new TableController<>(UpsertItEntity.Hooked.class, executor);
    }

    @BeforeEach
    void createTables(@NotNull Connection connection) throws SQLException {
        UpsertItEntity.EVENTS.clear();
        try (Statement statement = connection.createStatement()) {
            for (TableMeta table : List.of(PLAIN_TABLE, HOOKED_TABLE)) {
                for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(table))) {
                    statement.execute(ddl);
                }
                // CREATE TABLE carries no indexes: they are separate operations, as the reconciler
                // emits them.
                for (IndexMeta index : table.indexes()) {
                    for (String ddl :
                            DIALECT.ddl(new SchemaOperation.CreateIndex(table.name(), index))) {
                        statement.execute(ddl);
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- ignore()

    // Pins DATABASE-UPSERT-3, DATABASE-CORE-UPSERT-1.
    @Test
    void ignoreInsertsANewKeyAndFillsTheCandidate() {
        ignoreInsertsANewKey(plain, UpsertItEntity.Plain::new);
    }

    // Pins DATABASE-UPSERT-3, DATABASE-CORE-UPSERT-2.
    @Test
    void ignoreInsertsANewKeyAndFillsTheCandidateOnAHookedEntity() {
        ignoreInsertsANewKey(hooked, UpsertItEntity.Hooked::new);
    }

    private <E extends UpsertItEntity> void ignoreInsertsANewKey(
            TableController<E> table, Supplier<E> factory) {
        E candidate = entity(factory, "a", "first");

        boolean inserted = table.upsert(candidate).onConflict("code").ignore();

        assertThat(inserted).isTrue();
        assertThat(table.count()).isEqualTo(1);
        assertThat(candidate.id()).isNotNull();
        assertThat(candidate.version()).isEqualTo(1L);
        assertThat(candidate.createdAt()).isNotNull();
        assertThat(candidate.updatedAt()).isEqualTo(candidate.createdAt());
        assertThat(candidate.externalId()).hasSize(36);
        E stored = table.get(candidate.requireId()).orElseThrow();
        assertThat(stored.label()).isEqualTo("first");
        assertThat(stored.externalId()).isEqualTo(candidate.externalId());
        assertThat(stored.createdAt()).isEqualTo(candidate.createdAt());
    }

    // Pins DATABASE-UPSERT-3, DATABASE-CORE-UPSERT-1.
    @Test
    void ignoreOnAnExistingKeyChangesNothing() {
        ignoreOnAnExistingKey(plain, UpsertItEntity.Plain::new);
    }

    // Pins DATABASE-UPSERT-3, DATABASE-CORE-UPSERT-2.
    @Test
    void ignoreOnAnExistingKeyChangesNothingOnAHookedEntity() {
        ignoreOnAnExistingKey(hooked, UpsertItEntity.Hooked::new);
    }

    private <E extends UpsertItEntity> void ignoreOnAnExistingKey(
            TableController<E> table, Supplier<E> factory) {
        E first = entity(factory, "a", "first");
        assertThat(table.upsert(first).onConflict("code").ignore()).isTrue();
        UpsertItEntity.EVENTS.clear();

        E second = entity(factory, "a", "second");
        boolean inserted = table.upsert(second).onConflict("code").ignore();

        assertThat(inserted).isFalse();
        assertThat(table.count()).isEqualTo(1);
        assertThat(second.id()).isNull();
        E stored = table.get(first.requireId()).orElseThrow();
        assertThat(stored.label()).isEqualTo("first");
        assertThat(stored.version()).isEqualTo(1L);
        // ignore() on an existing key never reaches an insert, so no hook has anything to run for.
        assertThat(UpsertItEntity.EVENTS).isEmpty();
    }

    // --------------------------------------------------------------- replace()

    // Pins DATABASE-UPSERT-4.
    @Test
    void replaceOnANewKeyInsertsAndReturnsTheFilledCandidate() {
        UpsertItEntity.Plain candidate = entity(UpsertItEntity.Plain::new, "a", "first");

        UpsertItEntity.Plain written = plain.upsert(candidate).onConflict("code").replace();

        assertThat(written).isSameAs(candidate);
        assertThat(written.id()).isNotNull();
        assertThat(written.version()).isEqualTo(1L);
        assertThat(plain.count()).isEqualTo(1);
    }

    // Pins DATABASE-UPSERT-4, DATABASE-UPSERT-5, DATABASE-CORE-UPSERT-1.
    @Test
    void replaceOnAnExistingKeyOverwritesTheAttributesAndKeepsTheIdentityColumns() {
        replaceOnAnExistingKey(plain, UpsertItEntity.Plain::new);
    }

    // Pins DATABASE-UPSERT-4, DATABASE-UPSERT-5, DATABASE-CORE-UPSERT-2.
    @Test
    void replaceOnAnExistingKeyOverwritesTheAttributesAndKeepsTheIdentityColumnsOnAHookedEntity() {
        replaceOnAnExistingKey(hooked, UpsertItEntity.Hooked::new);
    }

    private <E extends UpsertItEntity> void replaceOnAnExistingKey(
            TableController<E> table, Supplier<E> factory) {
        E first = entity(factory, "a", "first");
        first.setQty(1);
        assertThat(table.upsert(first).onConflict("code").ignore()).isTrue();
        E originalRow = table.get(first.requireId()).orElseThrow();

        E replacement = entity(factory, "a", "second");
        replacement.setQty(2);
        // A caller-supplied framework value must never reach the update path.
        replacement.setVersion(99L);
        replacement.setExternalId("00000000-0000-0000-0000-000000000000");
        E written = table.upsert(replacement).onConflict("code").replace();

        assertThat(table.count()).isEqualTo(1);
        assertThat(written.id()).isEqualTo(first.id());
        assertThat(written.label()).isEqualTo("second");
        assertThat(written.version()).isEqualTo(2L);
        E stored = table.get(first.requireId()).orElseThrow();
        assertThat(stored.label()).isEqualTo("second");
        assertThat(stored.qty()).isEqualTo(2);
        assertThat(stored.version()).isEqualTo(2L);
        assertThat(stored.externalId()).isEqualTo(originalRow.externalId());
        assertThat(stored.createdAt()).isEqualTo(originalRow.createdAt());
        assertThat(stored.updatedAt()).isAfterOrEqualTo(originalRow.updatedAt());
        assertThat(written.externalId()).isEqualTo(originalRow.externalId());
        assertThat(written.createdAt()).isEqualTo(originalRow.createdAt());
        assertThat(written.updatedAt()).isEqualTo(stored.updatedAt());
    }

    // Pins DATABASE-UPSERT-2.
    @Test
    void aCompositeKeyMatchesAnyFieldOrder() {
        UpsertItEntity.Plain first = entity(UpsertItEntity.Plain::new, "a", "first");
        first.setRegion("eu");
        first.setQty(7);
        assertThat(plain.upsert(first).onConflict("region", "qty").ignore()).isTrue();

        UpsertItEntity.Plain other = entity(UpsertItEntity.Plain::new, "b", "second");
        other.setRegion("eu");
        other.setQty(7);
        UpsertItEntity.Plain written = plain.upsert(other).onConflict("qty", "region").replace();

        assertThat(plain.count()).isEqualTo(1);
        assertThat(written.id()).isEqualTo(first.id());
        assertThat(plain.get(first.requireId()).orElseThrow().code()).isEqualTo("b");
    }

    // ------------------------------------------------------- key validation

    // Pins DATABASE-UPSERT-2.
    @Test
    void onConflictRejectsAFieldSetThatIsNotAnEligibleUniqueIndex() {
        UpsertItEntity.Plain candidate = entity(UpsertItEntity.Plain::new, "a", "first");

        assertThatThrownBy(() -> plain.upsert(candidate).onConflict("label"))
                .as("a non-unique index is not accepted")
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(UpsertIT::namesTheEligibleIndexes);
        assertThatThrownBy(() -> plain.upsert(candidate).onConflict("slot"))
                .as("a partial unique index is not accepted")
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(UpsertIT::namesTheEligibleIndexes);
        assertThatThrownBy(() -> plain.upsert(candidate).onConflict("region"))
                .as("a strict subset of a composite index is not the index")
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(UpsertIT::namesTheEligibleIndexes);
        assertThatThrownBy(() -> plain.upsert(candidate).onConflict("code", "region", "qty"))
                .as("a superset of an index is not the index")
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(UpsertIT::namesTheEligibleIndexes);
        assertThatThrownBy(() -> plain.upsert(candidate).onConflict("nope"))
                .as("an unknown field")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("nope")
                .satisfies(UpsertIT::namesTheEligibleIndexes);
        assertThatThrownBy(() -> plain.upsert(candidate).onConflict("id"))
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(UpsertIT::namesTheEligibleIndexes);
        assertThatThrownBy(() -> plain.upsert(candidate).onConflict())
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(UpsertIT::namesTheEligibleIndexes);
        assertThat(plain.count()).isZero();
    }

    /** Both full unique indexes are named; the partial one (on slot) is not eligible and is not named. */
    private static void namesTheEligibleIndexes(@NotNull Throwable failure) {
        assertThat(failure)
                .hasMessageContaining("[code]")
                .hasMessageContaining("[region, qty]")
                .message()
                .doesNotContain("[slot]");
    }

    // Pins DATABASE-UPSERT-1.
    @Test
    void upsertRejectsAPersistedCandidate() {
        UpsertItEntity.Plain persisted = entity(UpsertItEntity.Plain::new, "a", "first");
        plain.upsert(persisted).onConflict("code").ignore();

        assertThatThrownBy(() -> plain.upsert(persisted))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("not persisted");
    }

    // ------------------------------------------------------------------ hooks

    // Pins DATABASE-UPSERT-6.
    @Test
    void beforeInsertRunsOnTheInsertPathOnly() {
        UpsertItEntity.Hooked first = entity(UpsertItEntity.Hooked::new, "a", "first");
        assertThat(hooked.upsert(first).onConflict("code").replace()).isSameAs(first);
        assertThat(UpsertItEntity.EVENTS).containsExactly("insert:a");

        UpsertItEntity.EVENTS.clear();
        hooked.upsert(entity(UpsertItEntity.Hooked::new, "a", "second"))
                .onConflict("code")
                .replace();

        assertThat(UpsertItEntity.EVENTS).doesNotContain("insert:a");
    }

    // Pins DATABASE-UPSERT-6.
    @Test
    void beforeUpdateRunsOnTheReplaceUpdatePathWithTheOldRowAsSnapshot() {
        hooked.upsert(entity(UpsertItEntity.Hooked::new, "a", "old")).onConflict("code").replace();
        UpsertItEntity.EVENTS.clear();

        hooked.upsert(entity(UpsertItEntity.Hooked::new, "a", "new")).onConflict("code").replace();

        assertThat(UpsertItEntity.EVENTS).containsExactly("update:old->new");
    }

    // Pins DATABASE-UPSERT-6.
    @Test
    void aThrowingInsertHookFailsTheCallAndLeavesTheTableUnchanged() {
        UpsertItEntity.Hooked candidate =
                entity(UpsertItEntity.Hooked::new, "a", UpsertItEntity.BOOM);

        assertThatThrownBy(() -> hooked.upsert(candidate).onConflict("code").ignore())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> hooked.upsert(candidate).onConflict("code").replace())
                .isInstanceOf(IllegalStateException.class);

        assertThat(hooked.count()).isZero();
        assertThat(candidate.id()).isNull();
    }

    // Pins DATABASE-UPSERT-6.
    @Test
    void aThrowingUpdateHookFailsTheCallAndLeavesTheRowUnchanged() {
        UpsertItEntity.Hooked first = entity(UpsertItEntity.Hooked::new, "a", "kept");
        hooked.upsert(first).onConflict("code").ignore();

        assertThatThrownBy(() ->
                        hooked.upsert(entity(UpsertItEntity.Hooked::new, "a", UpsertItEntity.BOOM))
                                .onConflict("code")
                                .replace())
                .isInstanceOf(IllegalStateException.class);

        UpsertItEntity.Hooked stored = hooked.get(first.requireId()).orElseThrow();
        assertThat(stored.label()).isEqualTo("kept");
        assertThat(stored.version()).isEqualTo(1L);
    }

    // ------------------------------------------------------------- update()

    // Pins DATABASE-UPSERT-11, DATABASE-UPSERT-13, DATABASE-CORE-UPSERT-4.
    @Test
    void updateOnANewKeyInsertsTheCandidateWithoutCallingChange() {
        updateOnANewKey(plain, UpsertItEntity.Plain::new);
    }

    // Pins DATABASE-UPSERT-11, DATABASE-UPSERT-12, DATABASE-UPSERT-13, DATABASE-CORE-UPSERT-4.
    @Test
    void updateOnANewKeyInsertsTheCandidateWithoutCallingChangeOnAHookedEntity() {
        updateOnANewKey(hooked, UpsertItEntity.Hooked::new);
        assertThat(UpsertItEntity.EVENTS).containsExactly("insert:a");
    }

    private <E extends UpsertItEntity> void updateOnANewKey(
            TableController<E> table, Supplier<E> factory) {
        E candidate = entity(factory, "a", "first");
        AtomicInteger calls = new AtomicInteger();

        E written = table.upsert(candidate).onConflict("code").update(e -> calls.incrementAndGet());

        assertThat(calls).hasValue(0);
        assertThat(written).isSameAs(candidate);
        assertThat(written.id()).isNotNull();
        assertThat(written.version()).isEqualTo(1L);
        assertThat(written.externalId()).hasSize(36);
        assertThat(table.count()).isEqualTo(1);
        assertThat(table.get(written.requireId()).orElseThrow().label()).isEqualTo("first");
    }

    // Pins DATABASE-UPSERT-11, DATABASE-UPSERT-5, DATABASE-UPSERT-13, DATABASE-CORE-UPSERT-4.
    @Test
    void updateOnAnExistingKeyRunsChangeOnceOnTheRowAndWritesIt() {
        updateOnAnExistingKey(plain, UpsertItEntity.Plain::new);
    }

    // Pins DATABASE-UPSERT-11, DATABASE-UPSERT-5, DATABASE-UPSERT-13, DATABASE-CORE-UPSERT-4.
    @Test
    void updateOnAnExistingKeyRunsChangeOnceOnTheRowAndWritesItOnAHookedEntity() {
        updateOnAnExistingKey(hooked, UpsertItEntity.Hooked::new);
    }

    private <E extends UpsertItEntity> void updateOnAnExistingKey(
            TableController<E> table, Supplier<E> factory) {
        E first = entity(factory, "a", "first");
        first.setQty(5);
        table.upsert(first).onConflict("code").ignore();
        E originalRow = table.get(first.requireId()).orElseThrow();
        AtomicInteger calls = new AtomicInteger();
        List<Integer> seenQty = new ArrayList<>();

        // The candidate's attributes and framework values are never written: only change's result
        // is.
        E candidate = entity(factory, "a", "ignored");
        candidate.setQty(100);
        candidate.setVersion(99L);
        E written =
                table.upsert(candidate)
                        .onConflict("code")
                        .update(row -> {
                            calls.incrementAndGet();
                            seenQty.add(row.qty());
                            row.setQty(row.qtyValue() + 1);
                        });

        assertThat(calls).hasValue(1);
        assertThat(seenQty).containsExactly(5);
        assertThat(written).isNotSameAs(candidate);
        assertThat(candidate.id()).isNull();
        assertThat(written.id()).isEqualTo(first.id());
        assertThat(written.qty()).isEqualTo(6);
        assertThat(written.version()).isEqualTo(2L);
        assertThat(table.count()).isEqualTo(1);
        E stored = table.get(first.requireId()).orElseThrow();
        assertThat(stored.qty()).isEqualTo(6);
        assertThat(stored.label()).isEqualTo("first");
        assertThat(stored.version()).isEqualTo(2L);
        assertThat(stored.externalId()).isEqualTo(originalRow.externalId());
        assertThat(stored.createdAt()).isEqualTo(originalRow.createdAt());
        assertThat(stored.updatedAt()).isAfterOrEqualTo(originalRow.updatedAt());
        assertThat(written.updatedAt()).isEqualTo(stored.updatedAt());
        assertThat(written.externalId()).isEqualTo(originalRow.externalId());
    }

    // Pins DATABASE-UPSERT-5, DATABASE-UPSERT-11.
    @Test
    void aChangeSettingFrameworkColumnsNeverReachesTheUpdate() {
        aChangeSettingFrameworkColumns(plain, UpsertItEntity.Plain::new);
    }

    // Pins DATABASE-UPSERT-5, DATABASE-UPSERT-11.
    @Test
    void aChangeSettingFrameworkColumnsNeverReachesTheUpdateOnAHookedEntity() {
        aChangeSettingFrameworkColumns(hooked, UpsertItEntity.Hooked::new);
    }

    private <E extends UpsertItEntity> void aChangeSettingFrameworkColumns(
            TableController<E> table, Supplier<E> factory) {
        E first = entity(factory, "a", "first");
        table.upsert(first).onConflict("code").ignore();
        E originalRow = table.get(first.requireId()).orElseThrow();

        E written =
                table.upsert(entity(factory, "a", "x"))
                        .onConflict("code")
                        .update(row -> {
                            row.setLabel("changed");
                            row.setVersion(99L);
                            row.setCreatedAt(java.time.Instant.parse("2001-01-01T00:00:00Z"));
                            row.setExternalId("00000000-0000-0000-0000-000000000000");
                        });

        // The framework columns come from the row as read, never from change; the version is read +
        // 1.
        E stored = table.get(first.requireId()).orElseThrow();
        assertThat(stored.label()).isEqualTo("changed");
        assertThat(stored.version()).isEqualTo(originalRow.versionValue() + 1);
        assertThat(stored.createdAt()).isEqualTo(originalRow.createdAt());
        assertThat(stored.externalId()).isEqualTo(originalRow.externalId());
        assertThat(written.version()).isEqualTo(originalRow.versionValue() + 1);
        assertThat(written.createdAt()).isEqualTo(originalRow.createdAt());
        assertThat(written.externalId()).isEqualTo(originalRow.externalId());
    }

    // Pins DATABASE-UPSERT-12, DATABASE-UPSERT-6.
    @Test
    void beforeUpdateRunsAfterChangeWithThePreChangeRowAsSnapshot() {
        hooked.upsert(entity(UpsertItEntity.Hooked::new, "a", "old")).onConflict("code").ignore();
        UpsertItEntity.EVENTS.clear();

        hooked.upsert(entity(UpsertItEntity.Hooked::new, "a", "candidate"))
                .onConflict("code")
                .update(row -> {
                    UpsertItEntity.EVENTS.add("change:" + row.label());
                    row.setLabel("changed");
                });

        // The hook sees the changed entity and the row as read, not the candidate and not the
        // changed row.
        assertThat(UpsertItEntity.EVENTS).containsExactly("change:old", "update:old->changed");
    }

    // Pins DATABASE-UPSERT-12.
    @Test
    void aThrowingBeforeUpdateHookFailsUpdateAndLeavesTheRowUnchanged() {
        UpsertItEntity.Hooked first = entity(UpsertItEntity.Hooked::new, "a", "kept");
        hooked.upsert(first).onConflict("code").ignore();

        assertThatThrownBy(() ->
                        hooked.upsert(entity(UpsertItEntity.Hooked::new, "a", "x"))
                                .onConflict("code")
                                .update(row -> row.setLabel(UpsertItEntity.BOOM)))
                .isInstanceOf(IllegalStateException.class);

        assertRowUnchanged(hooked, first);
    }

    // Pins DATABASE-UPSERT-14.
    @Test
    void aChangeAlteringAnOnConflictFieldFailsAndWritesNothing() {
        aChangeAlteringAnOnConflictField(plain, UpsertItEntity.Plain::new);
    }

    // Pins DATABASE-UPSERT-14.
    @Test
    void aChangeAlteringAnOnConflictFieldFailsAndWritesNothingOnAHookedEntity() {
        aChangeAlteringAnOnConflictField(hooked, UpsertItEntity.Hooked::new);
        assertThat(UpsertItEntity.EVENTS).as("the hook never ran: nothing was written").isEmpty();
    }

    private <E extends UpsertItEntity> void aChangeAlteringAnOnConflictField(
            TableController<E> table, Supplier<E> factory) {
        E first = entity(factory, "a", "kept");
        table.upsert(first).onConflict("code").ignore();
        UpsertItEntity.EVENTS.clear();

        assertThatThrownBy(() ->
                        table.upsert(entity(factory, "a", "x"))
                                .onConflict("code")
                                .update(row -> {
                                    row.setLabel("changed");
                                    row.setCode("other");
                                }))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("onConflict field 'code'");

        assertRowUnchanged(table, first);
    }

    // Pins DATABASE-UPSERT-14.
    @Test
    void aChangeAlteringAnyFieldOfACompositeKeyFailsAndWritesNothing() {
        UpsertItEntity.Plain first = entity(UpsertItEntity.Plain::new, "kept-code", "kept");
        first.setRegion("eu");
        first.setQty(7);
        plain.upsert(first).onConflict("region", "qty").ignore();
        UpsertItEntity.Plain candidate = entity(UpsertItEntity.Plain::new, "b", "x");
        candidate.setRegion("eu");
        candidate.setQty(7);

        assertThatThrownBy(() ->
                        plain.upsert(candidate)
                                .onConflict("region", "qty")
                                .update(row -> row.setQty(8)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("onConflict field 'qty'");

        assertThat(plain.get(first.requireId()).orElseThrow().qty()).isEqualTo(7);
        assertRowUnchanged(plain, first);
    }

    // Pins DATABASE-UPSERT-14.
    @Test
    void aChangeAlteringTheIdFailsAndWritesNothing() {
        UpsertItEntity.Plain first = entity(UpsertItEntity.Plain::new, "a", "kept");
        plain.upsert(first).onConflict("code").ignore();

        assertThatThrownBy(() ->
                        plain.upsert(entity(UpsertItEntity.Plain::new, "a", "x"))
                                .onConflict("code")
                                .update(row -> {
                                    row.setLabel("changed");
                                    row.setId(first.requireId() + 1000);
                                }))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("changed id()");

        assertRowUnchanged(plain, first);
    }

    // Pins DATABASE-UPSERT-14.
    @Test
    void aThrowingChangePropagatesItsExceptionAndWritesNothing() {
        UpsertItEntity.Plain first = entity(UpsertItEntity.Plain::new, "a", "kept");
        plain.upsert(first).onConflict("code").ignore();
        IllegalArgumentException boom = new IllegalArgumentException("change failed on purpose");

        assertThatThrownBy(() ->
                        plain.upsert(entity(UpsertItEntity.Plain::new, "a", "x"))
                                .onConflict("code")
                                .update(row -> {
                                    row.setLabel("changed");
                                    throw boom;
                                }))
                .isSameAs(boom);

        assertRowUnchanged(plain, first);
    }

    /** One row, keeping its label, version 1 and update instant: nothing of a failed change was written. */
    private static <E extends UpsertItEntity> void assertRowUnchanged(
            TableController<E> table, E first) {
        assertThat(table.count()).isEqualTo(1);
        E stored = table.get(first.requireId()).orElseThrow();
        assertThat(stored.code()).isEqualTo(first.code());
        assertThat(stored.label()).isEqualTo("kept");
        assertThat(stored.version()).isEqualTo(1L);
        assertThat(stored.updatedAt()).isEqualTo(first.updatedAt());
    }

    // Pins DATABASE-UPSERT-14, DATABASE-UPSERT-8.
    @Test
    void aFailedChangeLeavesTheCallersTransactionUsable() {
        UpsertItEntity.Plain first = entity(UpsertItEntity.Plain::new, "a", "kept");
        plain.upsert(first).onConflict("code").ignore();

        transactions.transaction(() -> {
            assertThatThrownBy(() ->
                            plain.upsert(entity(UpsertItEntity.Plain::new, "a", "x"))
                                    .onConflict("code")
                                    .update(row -> row.setCode("other")))
                    .isInstanceOf(KekropDatabaseException.class);
            plain.upsert(entity(UpsertItEntity.Plain::new, "b", "later"))
                    .onConflict("code")
                    .ignore();
            return null;
        });

        assertThat(plain.count()).isEqualTo(2);
    }

    // Pins DATABASE-UPSERT-1.
    @Test
    void updateIsOnlyReachableAfterOnConflictAndRejectsAPersistedCandidateAtTheUpsertCall() {
        UpsertItEntity.Plain persisted = entity(UpsertItEntity.Plain::new, "a", "first");
        plain.upsert(persisted).onConflict("code").update(row -> {});

        assertThat(persisted.id()).isNotNull();
        assertThatThrownBy(() -> plain.upsert(persisted))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("not persisted");
    }

    // ------------------------------------------------------------ concurrency

    // Pins DATABASE-UPSERT-13, DATABASE-UPSERT-8, DATABASE-UPSERT-9, DATABASE-CORE-UPSERT-4.
    @Test
    void aLostInsertRaceMovesUpdateToTheExistingRowPathAndChangeRunsOnce() throws Exception {
        AtomicInteger calls = new AtomicInteger();

        concurrentFirstInsert(
                plain,
                UpsertItEntity.Plain::new,
                t -> {
                    t.update(row -> {
                        calls.incrementAndGet();
                        row.setLabel("changed");
                    });
                    return 0L;
                });

        // The first call inserts (no change); the second lost the INSERT race and ran change once
        // on the row.
        assertThat(calls).hasValue(1);
        assertThat(plain.fetch().stream().filter(e -> "k".equals(e.code())).toList())
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.label()).isEqualTo("changed");
                    assertThat(row.version()).isEqualTo(2L);
                });
    }

    // Pins DATABASE-UPSERT-13, DATABASE-UPSERT-12, DATABASE-UPSERT-7.
    @Test
    void aLostInsertRaceOnAHookedEntityRunsBeforeUpdateAfterChange() throws Exception {
        AtomicInteger calls = new AtomicInteger();

        concurrentFirstInsert(
                hooked,
                UpsertItEntity.Hooked::new,
                t -> {
                    t.update(row -> {
                        calls.incrementAndGet();
                        row.setLabel("changed");
                    });
                    return 0L;
                });

        assertThat(calls).hasValue(1);
        assertThat(UpsertItEntity.EVENTS).contains("insert:k", "update:first->changed");
    }

    private static final int COUNTER_THREADS = 8;
    private static final int COUNTER_ITERATIONS = 25;

    // Pins DATABASE-UPSERT-8, DATABASE-UPSERT-9, DATABASE-UPSERT-11, DATABASE-UPSERT-13,
    // DATABASE-CORE-UPSERT-4 (#745's Done-when: the concurrent create-or-increment).
    @Test
    void concurrentCreateOrIncrementOnOneInitiallyAbsentKeyLosesNoIncrementAndFailsNoTransaction()
            throws Exception {
        concurrentCounter(plain, UpsertItEntity.Plain::new);
    }

    // Pins DATABASE-UPSERT-8, DATABASE-UPSERT-9, DATABASE-UPSERT-12, DATABASE-UPSERT-13.
    @Test
    void concurrentCreateOrIncrementOnAHookedEntityLosesNoIncrementAndFailsNoTransaction()
            throws Exception {
        concurrentCounter(hooked, UpsertItEntity.Hooked::new);
    }

    /**
     * Eight threads x 25 iterations ({@code COUNTER_THREADS} x {@code COUNTER_ITERATIONS}), each iteration in its own
     * outer transaction that also inserts an unrelated row and then {@code update}s the counter of one
     * initially absent key. A start gate lines the threads up; the contention is the point, so no sleeps.
     */
    private <E extends UpsertItEntity> void concurrentCounter(
            TableController<E> table, Supplier<E> factory) throws Exception {
        CountDownLatch startGate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(COUNTER_THREADS)) {
            // close() would wait for tasks still parked on a latch, so the latches are released
            // first.
            try {
                List<Future<?>> workers = new ArrayList<>();
                for (int thread = 0; thread < COUNTER_THREADS; thread++) {
                    int threadNo = thread;
                    workers.add(
                            pool.submit(() -> {
                                await(startGate);
                                for (int i = 0; i < COUNTER_ITERATIONS; i++) {
                                    int iteration = i;
                                    transactions.transaction(() -> {
                                        E unrelated =
                                                entity(
                                                        factory,
                                                        "u-" + threadNo + "-" + iteration,
                                                        "unrelated");
                                        executor.save(unrelated);
                                        E counter = entity(factory, "k", "counter");
                                        counter.setQty(1);
                                        return table.upsert(counter)
                                                .onConflict("code")
                                                .update(c -> c.setQty(c.qtyValue() + 1));
                                    });
                                }
                                return null;
                            }));
                }
                startGate.countDown();
                for (Future<?> worker : workers) {
                    // A failed transaction (including a lost-race give-up) surfaces here.
                    worker.get(120, TimeUnit.SECONDS);
                }
            } finally {
                startGate.countDown();
                pool.shutdownNow();
            }
        }

        List<E> keyed = table.fetch().stream().filter(e -> "k".equals(e.code())).toList();
        assertThat(keyed)
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.qty()).isEqualTo(COUNTER_THREADS * COUNTER_ITERATIONS);
                    // One insert and 199 locked updates.
                    assertThat(row.version())
                            .isEqualTo((long) COUNTER_THREADS * COUNTER_ITERATIONS);
                });
        assertThat(table.fetch().stream().filter(e -> e.codeValue().startsWith("u-")).count())
                .isEqualTo(COUNTER_THREADS * COUNTER_ITERATIONS);
    }

    // Pins DATABASE-UPSERT-8.
    @Test
    void twoTransactionsIgnoringTheSameNewKeyBothCommit() throws Exception {
        long trues =
                concurrentFirstInsert(plain, UpsertItEntity.Plain::new, t -> t.ignore() ? 1L : 0L);

        assertThat(trues).isEqualTo(1L);
    }

    // Pins DATABASE-UPSERT-8, DATABASE-UPSERT-9.
    @Test
    void twoTransactionsIgnoringTheSameNewKeyBothCommitOnAHookedEntity() throws Exception {
        long trues =
                concurrentFirstInsert(
                        hooked, UpsertItEntity.Hooked::new, t -> t.ignore() ? 1L : 0L);

        assertThat(trues).isEqualTo(1L);
    }

    // Pins DATABASE-UPSERT-8.
    @Test
    void twoTransactionsReplacingTheSameNewKeyBothCommit() throws Exception {
        concurrentFirstInsert(
                plain,
                UpsertItEntity.Plain::new,
                t -> {
                    t.replace();
                    return 0L;
                });

        assertThat(plain.fetch().stream().filter(e -> "k".equals(e.code())).toList())
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.label()).isEqualTo("second");
                    assertThat(row.version()).isEqualTo(2L);
                });
    }

    // Pins DATABASE-UPSERT-8, DATABASE-UPSERT-9, DATABASE-UPSERT-7.
    @Test
    void twoTransactionsReplacingTheSameNewKeyBothCommitOnAHookedEntity() throws Exception {
        concurrentFirstInsert(
                hooked,
                UpsertItEntity.Hooked::new,
                t -> {
                    t.replace();
                    return 0L;
                });

        assertThat(hooked.fetch().stream().filter(e -> "k".equals(e.code())).toList())
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.label()).isEqualTo("second");
                    assertThat(row.version()).isEqualTo(2L);
                });
        // The loser's @BeforeInsert had already run when its INSERT found the key taken (recorded
        // exception).
        assertThat(UpsertItEntity.EVENTS).contains("insert:k", "update:first->second");
    }

    /**
     * Two threads, each in its own outer transaction that also writes an unrelated row, upsert the same new
     * key; the first holds its transaction open on a latch while the second runs. Asserts both transactions
     * commit, exactly one keyed row exists and both unrelated rows exist; returns the sum of the terminal
     * results (the number of {@code ignore()} calls that returned {@code true}).
     */
    private <E extends UpsertItEntity> long concurrentFirstInsert(
            TableController<E> table,
            Supplier<E> factory,
            Function<org.kekrop.database.KekropUpsertOnConflict<E>, Long> terminal)
            throws Exception {
        CountDownLatch firstWrote = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            // close() would wait for tasks still parked on a latch, so the latches are released
            // first.
            try {
                Future<Long> first =
                        pool.submit(
                                inOuterTransaction(
                                        table,
                                        factory,
                                        "unrelated-1",
                                        "first",
                                        terminal,
                                        () -> {
                                            firstWrote.countDown();
                                            await(releaseFirst);
                                        }));
                assertThat(firstWrote.await(30, TimeUnit.SECONDS)).isTrue();
                Future<Long> second =
                        pool.submit(
                                inOuterTransaction(
                                        table,
                                        factory,
                                        "unrelated-2",
                                        "second",
                                        terminal,
                                        () -> {}));
                // Release the first transaction only once the second one is provably blocked on its
                // lock:
                // otherwise on a slow runner the second could start after the commit and never take
                // the race path.
                awaitABackendBlockedOnALock();
                assertThat(second.isDone())
                        .as("second blocked on the first's uncommitted key")
                        .isFalse();
                releaseFirst.countDown();

                long trues = first.get(30, TimeUnit.SECONDS) + second.get(30, TimeUnit.SECONDS);

                assertThat(table.count()).isEqualTo(3);
                List<String> codes = table.fetch().stream().map(UpsertItEntity::code).toList();
                assertThat(codes).containsExactlyInAnyOrder("k", "unrelated-1", "unrelated-2");
                return trues;
            } finally {
                releaseFirst.countDown();
                pool.shutdownNow();
            }
        }
    }

    /**
     * Polls {@code pg_stat_activity} on a separate connection until some other backend of this database
     * waits on a lock (the second upsert waiting for the first's transaction id), bounded at 30 seconds.
     */
    private static void awaitABackendBlockedOnALock() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        try (Connection monitor = ItDatabaseSettings.open();
                Statement statement = monitor.createStatement()) {
            while (System.nanoTime() < deadline) {
                try (ResultSet rows =
                        statement.executeQuery(
                                "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() "
                                        + "AND pid <> pg_backend_pid() AND wait_event_type = 'Lock'")) {
                    rows.next();
                    if (rows.getLong(1) > 0) {
                        return;
                    }
                }
                // Bounded by the deadline above; parkNanos, not sleep, as this is a poll with an
                // exit condition.
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(25));
                if (Thread.interrupted()) {
                    throw new InterruptedException(
                            "interrupted while waiting for a backend to block on a lock");
                }
            }
        }
        throw new AssertionError(
                "no backend was seen waiting on a lock within 30 seconds: the second upsert "
                        + "never blocked on the first transaction's uncommitted key");
    }

    private <E extends UpsertItEntity> @NotNull Callable<Long> inOuterTransaction(
            TableController<E> table,
            Supplier<E> factory,
            String unrelatedCode,
            String label,
            Function<org.kekrop.database.KekropUpsertOnConflict<E>, Long> terminal,
            Runnable afterUpsert) {
        return () ->
                transactions.transaction(() -> {
                    executor.save(entity(factory, unrelatedCode, "unrelated"));
                    Long result =
                            terminal.apply(
                                    table.upsert(entity(factory, "k", label)).onConflict("code"));
                    afterUpsert.run();
                    return result;
                });
    }

    private static void await(@NotNull CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch not released in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static <E extends UpsertItEntity> @NotNull E entity(
            @NotNull Supplier<E> factory, @NotNull String code, @NotNull String label) {
        E entity = factory.get();
        entity.setCode(code);
        entity.setLabel(label);
        return entity;
    }
}

package org.kekrop.it.sample;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.within;

/**
 * The end-to-end oracle for entity lifecycle hooks against a real PostgreSQL —
 * {@link AuditedItem}, a sample {@code @Table} entity declaring all three hooks, driven through the real
 * handler-generated glue and the {@code EntityAccess}/{@code CrudExecutor} runtime seam.
 * Covers, one {@code @Test} per scenario, the Task's own five-item scope list.
 */
@ExtendWith(SchemaResetExtension.class)
class LifecycleHooksIT {

    /**
     * Scenario 1: the motivating end-to-end scenario — {@code createdAt} stamped in {@code @BeforeInsert},
     * {@code updatedAt} stamped in {@code @BeforeUpdate}, the entity saved twice, both column values
     * asserted from the database itself (never merely from the in-memory instance).
     */
    @Test
    void insertAndUpdateStampCreatedAtAndUpdatedAtAndPersistBothToTheDatabase(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            AuditedItem item = new AuditedItem("first");

            item.save();
            Long id = item.id();
            assertThat(id).isNotNull();
            assertThat(item.getCreatedAt()).isNotNull();
            assertThat(item.getUpdatedAt()).isNull();
            // Compared against the in-memory value (not merely asserted non-null) so a write-side
            // regression that persists a wrong-but-non-null timestamp is caught here.
            assertThat(readInstantColumn(rawConnection, id, "created_at"))
                    .isCloseTo(item.getCreatedAt(), within(1, ChronoUnit.MILLIS));
            assertThat(readInstantColumn(rawConnection, id, "updated_at")).isNull();

            item.setName("second");
            item.save();
            assertThat(item.getUpdatedAt()).isNotNull();
            assertThat(readInstantColumn(rawConnection, id, "created_at"))
                    .isCloseTo(item.getCreatedAt(), within(1, ChronoUnit.MILLIS));
            assertThat(readInstantColumn(rawConnection, id, "updated_at"))
                    .isCloseTo(item.getUpdatedAt(), within(1, ChronoUnit.MILLIS));
        }
    }

    /**
     * Scenario 2: {@code old} carries the previous synchronised state — including right after an INSERT in
     * the very same session, with no intervening read, which is exactly what the after-INSERT snapshot
     * refresh point exists for. Without it, this immediately-following update would see
     * {@code old == null} instead.
     */
    @Test
    void beforeUpdateSeesThePreviousStateEvenRightAfterInsertWithNoInterveningRead() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            AuditedItem item = new AuditedItem("original");
            item.save();

            item.setName("renamed");
            item.save();

            assertThat(item.lastOldName()).isEqualTo("original");
        }
    }

    /**
     * Scenario 3: {@code KekropEntities.changedAttributes(old, this)} reports exactly the attributes that
     * changed — neither under- nor over-reporting — across two updates: one that changes {@code name} and
     * one that changes nothing at all.
     */
    @Test
    void changedAttributesReportsExactlyWhatChangedBetweenOldAndCurrent() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            AuditedItem item = new AuditedItem("original");
            item.save();

            item.setName("renamed");
            item.save();
            assertThat(item.lastChangedAttributes()).isEqualTo(Set.of("name"));

            // A second update with no field mutated in between: nothing changed since the last sync.
            item.save();
            assertThat(item.lastChangedAttributes()).isEmpty();
        }
    }

    /**
     * Scenario 4: a {@code @BeforeInsert} hook that fills a {@code notNull} attribute ({@code createdAt})
     * lets {@code save} succeed — the ordering guarantee (hook runs strictly before the {@code notNull}
     * pre-check) observed through the outcome of a real {@code save} call, never asserted on
     * internals. A caller that never sets {@code createdAt} itself would otherwise trip the {@code notNull}
     * pre-check before any SQL is even built.
     */
    @Test
    void beforeInsertHookFillingANotNullAttributeLetsSaveSucceed() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            AuditedItem item = new AuditedItem("no createdAt set by the caller");

            assertThatCode(item::save).doesNotThrowAnyException();

            assertThat(item.id()).isNotNull();
            assertThat(item.getCreatedAt()).isNotNull();
        }
    }

    /**
     * Scenario 5: {@code @BeforeDelete} runs on a real {@code delete()} call, and no hook runs on a plain
     * read — a freshly loaded instance ({@code kekropFromRow}, always via the entity's own no-arg
     * constructor) must never have had {@link AuditedItem#insertHookRan()} flipped by the read path itself.
     */
    @Test
    void beforeDeleteRunsOnDeleteAndNoHookRunsOnAPlainRead() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<AuditedItem> table = db.table(AuditedItem.class);
            AuditedItem item = new AuditedItem("to be deleted");
            item.save();
            Long id = item.id();

            // A plain read: get() must not run any lifecycle hook. The freshly materialized instance is a
            // brand-new object (kekropFromRow), so its instrumentation fields prove the read path itself
            // never touched them.
            Optional<AuditedItem> loaded = table.get(id);
            assertThat(loaded).isPresent();
            assertThat(loaded.get().insertHookRan()).isFalse();
            assertThat(loaded.get().deleteHookRan()).isFalse();

            assertThat(item.deleteHookRan()).isFalse();
            item.delete();
            assertThat(item.deleteHookRan()).isTrue();
            assertThat(table.get(id)).isEmpty();
        }
    }

    private static @Nullable Instant readInstantColumn(@NotNull Connection connection, @NotNull Long id,
                                                         @NotNull String column) throws SQLException {
        String sql = "SELECT " + column + " FROM " + SampleDatabaseConfigs.auditedItemPhysicalTableName()
                + " WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).isTrue();
                Timestamp timestamp = resultSet.getTimestamp(column);
                return timestamp == null ? null : timestamp.toInstant();
            }
        }
    }
}

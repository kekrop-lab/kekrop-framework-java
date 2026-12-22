package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-HOOKS-1, DATABASE-CORE-HOOKS-3, DATABASE-CORE-HOOKS-4, DATABASE-CORE-HOOKS-5.
/**
 * Bucket-A contract oracle for {@link CrudExecutor}'s lifecycle-hook and snapshot-refresh seam
 * ({@code DATABASE-CORE-HOOKS-2}): hook-before-{@code notNull}-check ordering on the
 * insert/update branches, the id-change fail-fast shared by all three hook kinds, "no hook on read", the
 * three snapshot-refresh points (after a read, after a successful INSERT, after a successful UPDATE),
 * that a failed statement leaves the snapshot untouched, and that an {@link EntityAccess} overriding none
 * of the new default methods pays nothing. Same fake-JDBC rig as {@link CrudExecutorTest} — no real JDBC
 * driver, no Mockito.
 */
@DisplayName("CrudExecutor lifecycle-hook and snapshot-refresh seam")
class CrudExecutorHookTest {

    private static final TableMeta META =
            new TableMeta(
                    "hook_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null),
                            new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, false, null)),
                    List.of());

    /**
     * Same shape as {@link TestEntity}: a plain mutable object standing in for what the handler (a later
     * slice) would generate. A hook's "body" is wired directly by the test via {@link HookAccess}'s
     * callbacks, mutating this entity exactly as generated invocation glue would call into a user's own
     * {@code @BeforeInsert}/{@code @BeforeUpdate}/{@code @BeforeDelete} method.
     */
    private static final class HookEntity implements KekropEntity {
        private @Nullable Long id;
        private @Nullable String name;
        private final @Nullable Boolean active;

        HookEntity(@Nullable Long id, @Nullable String name, @Nullable Boolean active) {
            this.id = id;
            this.name = name;
            this.active = active;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }

        @Nullable
        String name() {
            return name;
        }

        @Nullable
        Boolean active() {
            return active;
        }

        void setId(long id) {
            this.id = id;
        }

        void setName(@Nullable String name) {
            this.name = name;
        }
    }

    /**
     * A configurable {@link EntityAccess}: every hook/snapshot method is the inherited no-op default
     * unless a test wires a callback, and every invocation is counted so a test can assert exactly what
     * ran and how many times.
     */
    private static final class HookAccess implements EntityAccess<HookEntity> {
        int beforeInsertCalls;
        int beforeUpdateCalls;
        int beforeDeleteCalls;
        int refreshSnapshotCalls;
        @Nullable HookEntity snapshotToReturn;
        @Nullable Consumer<HookEntity> onBeforeInsert;
        @Nullable BiConsumer<HookEntity, HookEntity> onBeforeUpdate;
        @Nullable Consumer<HookEntity> onBeforeDelete;

        @Override
        public @Nullable Object attributeValue(
                @NotNull HookEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "name" -> entity.name();
                case "active" -> entity.active();
                default ->
                        throw new IllegalArgumentException("Unknown attribute: " + attributeName);
            };
        }

        @Override
        public void writeId(@NotNull HookEntity entity, long id) {
            entity.setId(id);
        }

        @Override
        public @NotNull HookEntity fromRow(@NotNull ResultSet row) throws SQLException {
            Long id = (Long) row.getObject("id");
            String name = (String) row.getObject("name");
            Boolean active = (Boolean) row.getObject("active");
            return new HookEntity(id, name, active);
        }

        @Override
        public void beforeInsert(@NotNull HookEntity entity) {
            beforeInsertCalls++;
            if (onBeforeInsert != null) {
                onBeforeInsert.accept(entity);
            }
        }

        @Override
        public void beforeUpdate(@NotNull HookEntity entity, @Nullable HookEntity snapshot) {
            beforeUpdateCalls++;
            if (onBeforeUpdate != null) {
                onBeforeUpdate.accept(entity, snapshot);
            }
        }

        @Override
        public void beforeDelete(@NotNull HookEntity entity) {
            beforeDeleteCalls++;
            if (onBeforeDelete != null) {
                onBeforeDelete.accept(entity);
            }
        }

        @Override
        public @Nullable HookEntity snapshot(@NotNull HookEntity entity) {
            return snapshotToReturn;
        }

        @Override
        public void refreshSnapshot(@NotNull HookEntity entity) {
            refreshSnapshotCalls++;
        }

        @Override
        public @Nullable Long versionValue(@NotNull HookEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull HookEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }
    }

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(HookEntity.class, META);
        EntityRegistry.registerAccess(HookEntity.class, new HookAccess());
    }

    @BeforeEach
    void resetAccess() {
        HookAccess access = access();
        access.beforeInsertCalls = 0;
        access.beforeUpdateCalls = 0;
        access.beforeDeleteCalls = 0;
        access.refreshSnapshotCalls = 0;
        access.snapshotToReturn = null;
        access.onBeforeInsert = null;
        access.onBeforeUpdate = null;
        access.onBeforeDelete = null;
    }

    private static @NotNull HookAccess access() {
        return (HookAccess) EntityRegistry.accessOf(HookEntity.class);
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        return new CrudExecutor(new TestDialect(), transactionContext, "");
    }

    // --- insert branch: hook-before-notNull-check ordering, id-change fail-fast
    // -------------------

    @Test
    @DisplayName(
            "save() insert: the @BeforeInsert hook runs before the notNull pre-check, so it can fill "
                    + "a notNull attribute the check would otherwise reject")
    void beforeInsertHookRunsBeforeNotNullCheckAndCanFillIt() {
        access().onBeforeInsert = e -> e.setName("Ada");
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        CrudExecutor executor = executor(script);
        HookEntity entity =
                new HookEntity(null, null, true); // "name" starts null: would fail notNull

        executor.save(entity);

        assertThat(entity.name()).isEqualTo("Ada");
        assertThat(access().beforeInsertCalls).isEqualTo(1);
        assertThat(script.lastBinds()).containsExactly("Ada", true);
    }

    @Test
    @DisplayName(
            "save() insert: a hook that changes id() fails fast, naming the entity class and both id "
                    + "values, before any SQL is built")
    void beforeInsertHookChangingIdFailsFast() {
        access().onBeforeInsert = e -> e.setId(999L);
        Script script = new Script();
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(null, "Ada", true);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(HookEntity.class.getName())
                .hasMessageContaining("null")
                .hasMessageContaining("999");
        assertThat(script.executedSql).isEmpty();
    }

    // --- update branch: hook-before-notNull-check ordering, snapshot passed in, id-change
    // fail-fast

    @Test
    @DisplayName(
            "save() update: the @BeforeUpdate hook runs before the notNull pre-check, receiving the "
                    + "entity's own snapshot (EntityAccess.snapshot()) as its parameter")
    void beforeUpdateHookRunsBeforeNotNullCheckAndReceivesSnapshot() {
        HookAccess access = access();
        HookEntity storedSnapshot = new HookEntity(7L, "Old", false);
        access.snapshotToReturn = storedSnapshot;
        List<HookEntity> capturedSnapshots = new ArrayList<>();
        access.onBeforeUpdate =
                (entity, snapshot) -> {
                    capturedSnapshots.add(snapshot);
                    entity.setName("Ada");
                };
        Script script = new Script();
        CrudExecutor executor = executor(script);
        HookEntity entity =
                new HookEntity(7L, null, true); // "name" starts null: would fail notNull

        executor.save(entity);

        assertThat(entity.name()).isEqualTo("Ada");
        assertThat(capturedSnapshots).containsExactly(storedSnapshot);
    }

    @Test
    @DisplayName(
            "save() update: a hook that changes id() fails fast, naming the entity class and both id "
                    + "values, before any SQL is built")
    void beforeUpdateHookChangingIdFailsFast() {
        access().onBeforeUpdate = (entity, snapshot) -> entity.setId(888L);
        Script script = new Script();
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(7L, "Ada", true);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(HookEntity.class.getName())
                .hasMessageContaining("7")
                .hasMessageContaining("888");
        assertThat(script.executedSql).isEmpty();
    }

    // --- delete branch: hook runs, id-change fail-fast
    // ----------------------------------------------

    @Test
    @DisplayName(
            "delete(): the @BeforeDelete hook runs inside the write transaction, before the DELETE "
                    + "is issued")
    void beforeDeleteHookRuns() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(9L, "Ada", true);

        executor.delete(entity);

        assertThat(access().beforeDeleteCalls).isEqualTo(1);
        assertThat(script.executedSql).containsExactly("DELETE FROM hook_entity WHERE id = ?");
    }

    @Test
    @DisplayName(
            "delete(): a hook that changes id() fails fast, naming the entity class and both id "
                    + "values, before any SQL is built")
    void beforeDeleteHookChangingIdFailsFast() {
        access().onBeforeDelete = e -> e.setId(555L);
        Script script = new Script();
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(9L, "Ada", true);

        assertThatThrownBy(() -> executor.delete(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(HookEntity.class.getName())
                .hasMessageContaining("9")
                .hasMessageContaining("555");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "deleteIfExists(): the @BeforeDelete hook runs exactly once, on the same shared path "
                    + "as delete()")
    void beforeDeleteHookRunsOnDeleteIfExistsToo() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(9L, "Ada", true);

        boolean result = executor.deleteIfExists(entity);

        assertThat(result).isTrue();
        assertThat(access().beforeDeleteCalls).isEqualTo(1);
        assertThat(script.executedSql).containsExactly("DELETE FROM hook_entity WHERE id = ?");
    }

    @Test
    @DisplayName(
            "deleteIfExists(): a hook that changes id() fails fast, naming the entity class and "
                    + "both id values, before any SQL is built")
    void beforeDeleteHookChangingIdFailsFastOnDeleteIfExistsToo() {
        access().onBeforeDelete = e -> e.setId(555L);
        Script script = new Script();
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(9L, "Ada", true);

        assertThatThrownBy(() -> executor.deleteIfExists(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(HookEntity.class.getName())
                .hasMessageContaining("9")
                .hasMessageContaining("555");
        assertThat(script.executedSql).isEmpty();
    }

    // --- no hook on read; snapshot refresh points
    // ----------------------------------------------------

    @Test
    @DisplayName("get(): reading a row refreshes the snapshot but never invokes any before* hook")
    void getRefreshesSnapshotButNeverInvokesAHook() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 3L, "name", "Ada", "active", true));
        CrudExecutor executor = executor(script);

        Optional<HookEntity> found = executor.get(HookEntity.class, 3L);

        assertThat(found).isPresent();
        HookAccess access = access();
        assertThat(access.refreshSnapshotCalls).isEqualTo(1);
        assertThat(access.beforeInsertCalls).isZero();
        assertThat(access.beforeUpdateCalls).isZero();
        assertThat(access.beforeDeleteCalls).isZero();
    }

    @Test
    @DisplayName("save() insert: a successful INSERT refreshes the snapshot exactly once")
    void successfulInsertRefreshesSnapshotOnce() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(null, "Ada", true);

        executor.save(entity);

        assertThat(access().refreshSnapshotCalls).isEqualTo(1);
    }

    @Test
    @DisplayName("save() update: a successful UPDATE refreshes the snapshot exactly once")
    void successfulUpdateRefreshesSnapshotOnce() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(7L, "Ada", true);

        executor.save(entity);

        assertThat(access().refreshSnapshotCalls).isEqualTo(1);
    }

    @Test
    @DisplayName("save() update: a failed UPDATE (0 affected rows) leaves the snapshot untouched")
    void failedUpdateDoesNotRefreshSnapshot() {
        Script script = new Script();
        script.updateCount = 0;
        CrudExecutor executor = executor(script);
        HookEntity entity = new HookEntity(7L, "Ada", true);

        assertThatThrownBy(() -> executor.save(entity)).isInstanceOf(KekropDatabaseException.class);

        assertThat(access().refreshSnapshotCalls).isZero();
    }

    // --- an EntityAccess overriding none of the new default methods pays nothing
    // --------------------

    private static final class BareEntity implements KekropEntity {
        private @Nullable Long id;
        private final @Nullable String name;

        BareEntity(@Nullable Long id, @Nullable String name) {
            this.id = id;
            this.name = name;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }

        @Nullable
        String name() {
            return name;
        }

        void setId(long id) {
            this.id = id;
        }
    }

    private static final class BareAccess implements EntityAccess<BareEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull BareEntity entity, @NotNull String attributeName) {
            if (attributeName.equals("name")) {
                return entity.name();
            }
            throw new IllegalArgumentException("Unknown attribute: " + attributeName);
        }

        @Override
        public void writeId(@NotNull BareEntity entity, long id) {
            entity.setId(id);
        }

        @Override
        public @NotNull BareEntity fromRow(@NotNull ResultSet row) throws SQLException {
            return new BareEntity((Long) row.getObject("id"), (String) row.getObject("name"));
        }

        // No beforeInsert/beforeUpdate/beforeDelete/snapshot/refreshSnapshot override: this is
        // exactly
        // the "entity declares no @BeforeUpdate" case the seam must make free.

        @Override
        public @Nullable Long versionValue(@NotNull BareEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull BareEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }
    }

    private static final TableMeta BARE_META =
            new TableMeta(
                    "bare_entity",
                    SchemaMode.MANAGED,
                    List.of(new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerBareEntity() {
        EntityRegistry.register(BareEntity.class, BARE_META);
        EntityRegistry.registerAccess(BareEntity.class, new BareAccess());
    }

    @Test
    @DisplayName(
            "an EntityAccess that overrides none of the hook/snapshot default methods runs save()/"
                    + "get() cleanly — the inherited no-op default, not a CrudExecutor branch, is what makes a "
                    + "hookless entity free")
    void entityAccessWithNoOverridesPaysNothing() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        CrudExecutor executor = executor(script);
        BareEntity entity = new BareEntity(null, "Ada"); // insert branch, id == null

        executor.save(entity);

        assertThat(entity.id()).isEqualTo(1L);
    }
}

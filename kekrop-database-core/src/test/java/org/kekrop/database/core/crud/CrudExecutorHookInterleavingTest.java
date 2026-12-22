package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropConstraintViolationException;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-HOOKS-4, DATABASE-CORE-HOOKS-5, DATABASE-CORE-HOOKS-6.
/**
 * Companion to {@link CrudExecutorHookTest}: failure interleavings
 * and snapshot-identity scenarios neither the implementation nor the review pass exercised — a hook that
 * throws (inside and outside an explicit transaction), a statement that fails on the JDBC level after the
 * hook already ran, a hook that clears a {@code notNull} attribute (the mirror of the already-pinned
 * "hook fills a notNull attribute" case), the {@code @BeforeDelete} throw path, and whether a second
 * {@code save} on a just-inserted entity is handed the snapshot captured right after that insert rather
 * than a stale or aliased one. Same fake-JDBC rig as {@link CrudExecutorHookTest} — no real JDBC driver,
 * no Mockito.
 */
@DisplayName("CrudExecutor hook/snapshot failure interleavings")
class CrudExecutorHookInterleavingTest {

    private static final TableMeta META =
            new TableMeta(
                    "interleaving_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null),
                            new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, false, null)),
                    List.of());

    /** Same shape as {@link CrudExecutorHookTest}'s {@code HookEntity}, plus a defensive {@link #copy()}
     * so the fake {@link EntityAccess} below can simulate a realistic (non-aliased) snapshot capture. */
    private static final class InterleavingEntity implements KekropEntity {
        private @Nullable Long id;
        private @Nullable String name;
        private final @Nullable Boolean active;

        InterleavingEntity(@Nullable Long id, @Nullable String name, @Nullable Boolean active) {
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

        @NotNull
        InterleavingEntity copy() {
            return new InterleavingEntity(id, name, active);
        }
    }

    /**
     * Unlike {@link CrudExecutorHookTest}'s {@code HookAccess}, {@link #refreshSnapshot} here actually
     * captures a defensive copy of the entity's current state (what a real, generated {@link EntityAccess}
     * would do) instead of only counting the call — needed to assert what a later {@code beforeUpdate}
     * hook is actually handed, not just that the seam called through.
     */
    private static final class InterleavingAccess implements EntityAccess<InterleavingEntity> {
        int beforeInsertCalls;
        int beforeUpdateCalls;
        int beforeDeleteCalls;
        int refreshSnapshotCalls;
        @Nullable InterleavingEntity capturedSnapshot;
        @Nullable Consumer<InterleavingEntity> onBeforeInsert;
        @Nullable BiConsumer<InterleavingEntity, InterleavingEntity> onBeforeUpdate;
        @Nullable Consumer<InterleavingEntity> onBeforeDelete;

        @Override
        public @Nullable Object attributeValue(
                @NotNull InterleavingEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "name" -> entity.name();
                case "active" -> entity.active();
                default ->
                        throw new IllegalArgumentException("Unknown attribute: " + attributeName);
            };
        }

        @Override
        public void writeId(@NotNull InterleavingEntity entity, long id) {
            entity.setId(id);
        }

        @Override
        public @NotNull InterleavingEntity fromRow(@NotNull ResultSet row) throws SQLException {
            Long id = (Long) row.getObject("id");
            String name = (String) row.getObject("name");
            Boolean active = (Boolean) row.getObject("active");
            return new InterleavingEntity(id, name, active);
        }

        @Override
        public void beforeInsert(@NotNull InterleavingEntity entity) {
            beforeInsertCalls++;
            if (onBeforeInsert != null) {
                onBeforeInsert.accept(entity);
            }
        }

        @Override
        public void beforeUpdate(
                @NotNull InterleavingEntity entity, @Nullable InterleavingEntity snapshot) {
            beforeUpdateCalls++;
            if (onBeforeUpdate != null) {
                onBeforeUpdate.accept(entity, snapshot);
            }
        }

        @Override
        public void beforeDelete(@NotNull InterleavingEntity entity) {
            beforeDeleteCalls++;
            if (onBeforeDelete != null) {
                onBeforeDelete.accept(entity);
            }
        }

        @Override
        public @Nullable InterleavingEntity snapshot(@NotNull InterleavingEntity entity) {
            return capturedSnapshot;
        }

        @Override
        public void refreshSnapshot(@NotNull InterleavingEntity entity) {
            refreshSnapshotCalls++;
            capturedSnapshot = entity.copy();
        }

        @Override
        public @Nullable Long versionValue(@NotNull InterleavingEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull InterleavingEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }
    }

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(InterleavingEntity.class, META);
        EntityRegistry.registerAccess(InterleavingEntity.class, new InterleavingAccess());
    }

    @BeforeEach
    void resetAccess() {
        InterleavingAccess access = access();
        access.beforeInsertCalls = 0;
        access.beforeUpdateCalls = 0;
        access.beforeDeleteCalls = 0;
        access.refreshSnapshotCalls = 0;
        access.capturedSnapshot = null;
        access.onBeforeInsert = null;
        access.onBeforeUpdate = null;
        access.onBeforeDelete = null;
    }

    private static @NotNull InterleavingAccess access() {
        return (InterleavingAccess) EntityRegistry.accessOf(InterleavingEntity.class);
    }

    private static @NotNull CrudExecutor executor(@NotNull TransactionContext context) {
        return new CrudExecutor(new TestDialect(), context, "");
    }

    // --- a hook that throws: rollback and snapshot untouched
    // ----------------------------------------

    @Test
    @DisplayName(
            "save() update: a @BeforeUpdate hook that throws inside an explicit transaction rolls "
                    + "back the shared connection, propagates unchanged, executes no SQL, and never refreshes the "
                    + "snapshot")
    void beforeUpdateHookThrowingInsideTransactionRollsBackAndLeavesSnapshotUntouched() {
        access().onBeforeUpdate =
                (entity, snapshot) -> {
                    throw new IllegalStateException("hook exploded");
                };
        Script script = new Script();
        TransactionContext context = new TransactionContext(FakeConnection.dataSource(script));
        CrudExecutor executor = executor(context);
        InterleavingEntity entity = new InterleavingEntity(7L, "Ada", true);

        assertThatThrownBy(() ->
                        context.transaction(() -> {
                            executor.save(entity);
                            return null;
                        }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("hook exploded");

        assertThat(script.events)
                .contains("connection.rollback")
                .doesNotContain("connection.commit");
        assertThat(script.executedSql).isEmpty();
        assertThat(access().refreshSnapshotCalls).isZero();
    }

    @Test
    @DisplayName(
            "save() insert: a @BeforeInsert hook that throws outside any explicit transaction "
                    + "propagates unchanged, opens no connection at all (withConnection is never reached), and "
                    + "never refreshes the snapshot")
    void beforeInsertHookThrowingOutsideTransactionOpensNoConnection() {
        access().onBeforeInsert =
                entity -> {
                    throw new IllegalStateException("hook exploded");
                };
        Script script = new Script();
        CrudExecutor executor = executor(new TransactionContext(FakeConnection.dataSource(script)));
        InterleavingEntity entity = new InterleavingEntity(null, "Ada", true);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("hook exploded");

        assertThat(script.connectionsIssued).isZero();
        assertThat(access().refreshSnapshotCalls).isZero();
    }

    @Test
    @DisplayName(
            "delete(): a @BeforeDelete hook that throws propagates unchanged and no DELETE is issued")
    void beforeDeleteHookThrowingIssuesNoSql() {
        access().onBeforeDelete =
                entity -> {
                    throw new IllegalStateException("hook exploded");
                };
        Script script = new Script();
        CrudExecutor executor = executor(new TransactionContext(FakeConnection.dataSource(script)));
        InterleavingEntity entity = new InterleavingEntity(9L, "Ada", true);

        assertThatThrownBy(() -> executor.delete(entity))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("hook exploded");

        assertThat(script.executedSql).isEmpty();
    }

    // --- a statement that fails AFTER the hook already ran
    // -------------------------------------------

    @Test
    @DisplayName(
            "save() insert: a genuine JDBC failure on the INSERT itself, after the @BeforeInsert hook "
                    + "already ran and mutated the entity, leaves that mutation standing in memory but never "
                    + "writes back a generated id and never refreshes the snapshot")
    void insertJdbcFailureAfterHookRanLeavesHookMutationButNoIdOrSnapshot() {
        access().onBeforeInsert = entity -> entity.setName("Ada"); // fills the notNull attribute
        Script script = new Script();
        script.failOnExecuteUpdate = new SQLException("boom");
        CrudExecutor executor = executor(new TransactionContext(FakeConnection.dataSource(script)));
        InterleavingEntity entity = new InterleavingEntity(null, null, true); // "name" starts null

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class);

        assertThat(access().beforeInsertCalls).isEqualTo(1);
        assertThat(entity.name()).isEqualTo("Ada"); // the hook's in-memory mutation is not undone
        assertThat(entity.id()).isNull(); // writeId() was never reached
        assertThat(access().refreshSnapshotCalls).isZero();
    }

    // --- a hook that clears a notNull attribute fails at the check, not earlier and not later
    // -------

    @Test
    @DisplayName(
            "save() insert: a @BeforeInsert hook that clears a previously-valid notNull attribute "
                    + "fails at the notNull check — the hook still ran (not earlier), and no SQL was built or "
                    + "executed (not later)")
    void beforeInsertHookClearingNotNullAttributeFailsAtTheCheck() {
        access().onBeforeInsert = entity -> entity.setName(null);
        Script script = new Script();
        CrudExecutor executor = executor(new TransactionContext(FakeConnection.dataSource(script)));
        InterleavingEntity entity = new InterleavingEntity(null, "Ada", true); // starts valid

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(InterleavingEntity.class.getName())
                .hasMessageContaining("name");

        assertThat(access().beforeInsertCalls).isEqualTo(1); // not earlier: the hook did run
        assertThat(script.executedSql).isEmpty(); // not later: no SQL reached the fake JDBC layer
    }

    @Test
    @DisplayName(
            "save() update: a @BeforeUpdate hook that clears a previously-valid notNull attribute "
                    + "fails at the notNull check — the hook still ran (not earlier), and no SQL was built or "
                    + "executed (not later)")
    void beforeUpdateHookClearingNotNullAttributeFailsAtTheCheck() {
        access().onBeforeUpdate = (entity, snapshot) -> entity.setName(null);
        Script script = new Script();
        CrudExecutor executor = executor(new TransactionContext(FakeConnection.dataSource(script)));
        InterleavingEntity entity = new InterleavingEntity(7L, "Ada", true); // starts valid

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(InterleavingEntity.class.getName())
                .hasMessageContaining("name");

        assertThat(access().beforeUpdateCalls).isEqualTo(1); // not earlier: the hook did run
        assertThat(script.executedSql).isEmpty(); // not later: no SQL reached the fake JDBC layer
    }

    // --- second save() on a just-inserted entity: the right snapshot, not aliased
    // --------------------

    @Test
    @DisplayName(
            "a second save() on a just-inserted entity hands its @BeforeUpdate hook the snapshot "
                    + "captured right after the INSERT — reflecting that post-insert state, not a later in-memory "
                    + "mutation made before the second save(), and not the same object reference as the live entity")
    void secondSaveOnJustInsertedEntityUsesThePostInsertSnapshot() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 42L));
        CrudExecutor executor = executor(new TransactionContext(FakeConnection.dataSource(script)));
        InterleavingEntity entity = new InterleavingEntity(null, "Ada", true);

        executor.save(entity); // insert -> refreshSnapshot captures {id=42, name="Ada"}
        assertThat(access().refreshSnapshotCalls).isEqualTo(1);
        assertThat(entity.id()).isEqualTo(42L);

        entity.setName(
                "Grace"); // the caller mutates the live entity after the insert, before saving
        // again
        List<InterleavingEntity> snapshotsSeenByHook = new ArrayList<>();
        access().onBeforeUpdate = (e, snapshot) -> snapshotsSeenByHook.add(snapshot);

        executor.save(entity); // id != null now -> update branch, queries access.snapshot(entity)

        assertThat(snapshotsSeenByHook).hasSize(1);
        InterleavingEntity snapshotSeen = snapshotsSeenByHook.getFirst();
        assertThat(snapshotSeen).isNotNull().isNotSameAs(entity);
        assertThat(snapshotSeen.id()).isEqualTo(42L);
        assertThat(snapshotSeen.name())
                .isEqualTo("Ada"); // the post-insert state, not the "Grace" mutation
    }

    // --- zero-cost claim across the WHOLE write path, not only insert()
    // -----------------------------

    /** An {@link EntityAccess} overriding none of the hook/snapshot default methods — the "no @BeforeUpdate
     * declared" case — exercised here across insert, update, delete AND get, not just insert
     * (the only branch {@link CrudExecutorHookTest}'s own equivalent fixture, {@code BareAccess}, covers). */
    private static final class ZeroOverrideEntity implements KekropEntity {
        private @Nullable Long id;
        private final @Nullable String name;

        ZeroOverrideEntity(@Nullable Long id, @Nullable String name) {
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

    private static final class ZeroOverrideAccess implements EntityAccess<ZeroOverrideEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull ZeroOverrideEntity entity, @NotNull String attributeName) {
            if (attributeName.equals("name")) {
                return entity.name();
            }
            throw new IllegalArgumentException("Unknown attribute: " + attributeName);
        }

        @Override
        public void writeId(@NotNull ZeroOverrideEntity entity, long id) {
            entity.setId(id);
        }

        @Override
        public @NotNull ZeroOverrideEntity fromRow(@NotNull ResultSet row) throws SQLException {
            return new ZeroOverrideEntity(
                    (Long) row.getObject("id"), (String) row.getObject("name"));
        }

        // No beforeInsert/beforeUpdate/beforeDelete/snapshot/refreshSnapshot override.

        @Override
        public @Nullable Long versionValue(@NotNull ZeroOverrideEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull ZeroOverrideEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }
    }

    private static final TableMeta ZERO_OVERRIDE_META =
            new TableMeta(
                    "zero_override_entity",
                    SchemaMode.MANAGED,
                    List.of(new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerZeroOverrideEntity() {
        EntityRegistry.register(ZeroOverrideEntity.class, ZERO_OVERRIDE_META);
        EntityRegistry.registerAccess(ZeroOverrideEntity.class, new ZeroOverrideAccess());
    }

    @Test
    @DisplayName(
            "insert, a second save() (update), delete, and get all run cleanly through an EntityAccess "
                    + "overriding none of the hook/snapshot default methods — the whole write path, not only "
                    + "insert(), pays nothing for a hookless entity")
    void wholeWritePathRunsCleanlyWithNoHookOverrides() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 5L));
        CrudExecutor executor = executor(new TransactionContext(FakeConnection.dataSource(script)));
        ZeroOverrideEntity entity = new ZeroOverrideEntity(null, "Ada");

        executor.save(entity); // insert
        assertThat(entity.id()).isEqualTo(5L);

        executor.save(entity); // update (id now set)
        assertThat(script.executedSql).hasSize(2);

        executor.delete(entity);
        assertThat(script.executedSql).hasSize(3);

        script.queryRows.add(Map.of("id", 5L, "name", "Ada"));
        assertThat(executor.get(ZeroOverrideEntity.class, 5L)).isPresent();
    }
}

package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropConstraintViolationException;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.SortKey;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.SchemaOperation;

// Pins DATABASE-CORE-ACCESS-2, DATABASE-CORE-CRUD-3, DATABASE-CORE-CRUD-4, DATABASE-CORE-CRUD-8,
// DATABASE-CORE-CRUD-9, DATABASE-CORE-CRUD-12, DATABASE-CORE-CRUD-13, DATABASE-CORE-CRUD-14.
/**
 * Adversarial edge-case coverage for {@link CrudExecutor}, companion to the Bucket-A oracle
 * {@link CrudExecutorTest}: bind-slot walking with repeated slots and an empty-attribute table, the
 * {@code notNull} pre-check on the UPDATE branch (only the INSERT branch is pinned by the existing
 * oracle), the dialect-misuse defensive fail-fasts inside {@code bindSlots}, table-name-prefix
 * application on UPDATE/DELETE (only INSERT/SELECT/COUNT are pinned by the existing oracle), a
 * generated-id boundary value, resource hygiene (every {@link java.sql.PreparedStatement}/{@link
 * java.sql.ResultSet} the executor opens is closed on both the success and the failure path — including
 * a genuine JDBC-level failure, not just the framework's own fail-fast exceptions), and transaction
 * interaction (bound-connection reuse across several {@link CrudExecutor} calls inside one {@link
 * TransactionContext#transaction}, and rollback when the executor itself fails fast mid-transaction).
 * Never Mockito (these are not infrastructure boundaries in the sense the project's Mockito-limits
 * rule means).
 */
@DisplayName("CrudExecutor adversarial edge cases")
class CrudExecutorAdversarialTest {

    /** Same shape as {@link TestEntity} but a distinct class, to avoid a duplicate-registration clash. */
    private static final class ProbeEntity implements KekropEntity {
        private @Nullable Long id;
        private final @Nullable String name;
        private final @Nullable Boolean active;

        ProbeEntity(@Nullable Long id, @Nullable String name, @Nullable Boolean active) {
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
    }

    private static final class ProbeAccess implements EntityAccess<ProbeEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull ProbeEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "name" -> entity.name();
                case "active" -> entity.active();
                default ->
                        throw new IllegalArgumentException("Unknown attribute: " + attributeName);
            };
        }

        @Override
        public void writeId(@NotNull ProbeEntity entity, long id) {
            entity.setId(id);
        }

        @Override
        public @NotNull ProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            Long id = (Long) row.getObject("id");
            String name = (String) row.getObject("name");
            Boolean active = (Boolean) row.getObject("active");
            return new ProbeEntity(id, name, active);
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
    }

    /** A probe entity with zero user attributes — only the framework-owned id. */
    private static final class EmptyAttributeEntity implements KekropEntity {
        private @Nullable Long id;

        EmptyAttributeEntity(@Nullable Long id) {
            this.id = id;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }

        void setId(long id) {
            this.id = id;
        }
    }

    private static final class EmptyAttributeAccess implements EntityAccess<EmptyAttributeEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull EmptyAttributeEntity entity, @NotNull String attributeName) {
            throw new IllegalArgumentException(
                    "Unknown attribute: " + attributeName + " — this table has none.");
        }

        @Override
        public void writeId(@NotNull EmptyAttributeEntity entity, long id) {
            entity.setId(id);
        }

        @Override
        public @NotNull EmptyAttributeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            return new EmptyAttributeEntity((Long) row.getObject("id"));
        }

        @Override
        public @Nullable Long versionValue(@NotNull EmptyAttributeEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull EmptyAttributeEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }
    }

    private static final TableMeta PROBE_META =
            new TableMeta(
                    "adversarial_probe",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null),
                            new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, false, null)),
                    List.of());

    private static final TableMeta EMPTY_META =
            new TableMeta("empty_probe", SchemaMode.MANAGED, List.of(), List.of());

    @BeforeAll
    static void registerEntities() {
        EntityRegistry.register(ProbeEntity.class, PROBE_META);
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeAccess());
        EntityRegistry.register(EmptyAttributeEntity.class, EMPTY_META);
        EntityRegistry.registerAccess(EmptyAttributeEntity.class, new EmptyAttributeAccess());
    }

    /**
     * Forwards every {@link Dialect} DML method to {@code delegate} — lets a test override exactly one
     * method (typically to return a deliberately broken {@link DmlStatement}) via an anonymous subclass,
     * without re-implementing the other four.
     */
    private static class ForwardingDialect implements Dialect {
        private final @NotNull Dialect delegate;

        ForwardingDialect(@NotNull Dialect delegate) {
            this.delegate = delegate;
        }

        @Override
        public @NotNull String name() {
            return delegate.name();
        }

        @Override
        public int supportedServerMajorVersion() {
            return delegate.supportedServerMajorVersion();
        }

        @Override
        public @NotNull DmlStatement insertSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            return delegate.insertSql(physicalTableName, table);
        }

        @Override
        public @NotNull DmlStatement updateSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate versionPredicate) {
            return delegate.updateSql(physicalTableName, table, versionPredicate);
        }

        @Override
        public @NotNull DmlStatement selectByIdSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            return delegate.selectByIdSql(physicalTableName, table);
        }

        @Override
        public @NotNull DmlStatement countSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate where) {
            return delegate.countSql(physicalTableName, table, where);
        }

        @Override
        public @NotNull DmlStatement deleteSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            return delegate.deleteSql(physicalTableName, table);
        }

        @Override
        public @NotNull DmlStatement upsertSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull String> keyColumns,
                boolean overwrite) {
            return delegate.upsertSql(physicalTableName, table, keyColumns, overwrite);
        }

        @Override
        public @NotNull DmlStatement deleteWhereSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where) {
            return delegate.deleteWhereSql(physicalTableName, table, where);
        }

        @Override
        public @NotNull DmlStatement lockedBatchSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where,
                int limit) {
            return delegate.lockedBatchSelectSql(physicalTableName, table, where, limit);
        }

        @Override
        public @NotNull DmlStatement lockedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where) {
            return delegate.lockedSelectSql(physicalTableName, table, where);
        }

        @Override
        public @NotNull List<@NotNull ActualTable> introspect(
                @NotNull Connection connection, @NotNull String tableNamePrefix)
                throws SQLException {
            return delegate.introspect(connection, tableNamePrefix);
        }

        @Override
        public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
            return delegate.ddl(operation);
        }

        @Override
        public @NotNull List<@NotNull String> externalIdBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            return delegate.externalIdBackfillDdl(physicalTableName, column);
        }

        @Override
        public @NotNull List<@NotNull String> timestampBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            return delegate.timestampBackfillDdl(physicalTableName, column);
        }

        @Override
        public @NotNull DmlStatement pagedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                boolean paged,
                @Nullable WherePredicate where) {
            return delegate.pagedSelectSql(physicalTableName, table, sortKeys, paged, where);
        }

        @Override
        public @NotNull DmlStatement pagedSelectWithTotalSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                @Nullable WherePredicate where) {
            return delegate.pagedSelectWithTotalSql(physicalTableName, table, sortKeys, where);
        }

        @Override
        public void lockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix)
                throws SQLException {
            delegate.lockChangeLog(connection, databaseName, tableNamePrefix);
        }

        @Override
        public void unlockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix)
                throws SQLException {
            delegate.unlockChangeLog(connection, databaseName, tableNamePrefix);
        }

        @Override
        public void ensureChangeLogHistoryTable(
                @NotNull Connection connection, @NotNull String tableNamePrefix)
                throws SQLException {
            delegate.ensureChangeLogHistoryTable(connection, tableNamePrefix);
        }

        @Override
        public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
                @NotNull Connection connection, @NotNull String tableNamePrefix)
                throws SQLException {
            return delegate.appliedChangeLogEntries(connection, tableNamePrefix);
        }

        @Override
        public void recordChangeLogApplied(
                @NotNull Connection connection,
                @NotNull String tableNamePrefix,
                @NotNull String id,
                @NotNull String checksum,
                boolean baseline)
                throws SQLException {
            delegate.recordChangeLogApplied(connection, tableNamePrefix, id, checksum, baseline);
        }

        @Override
        public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
            return delegate.changeLogDdl(operation);
        }
    }

    private static @NotNull TransactionContext transactionContext(@NotNull Script script) {
        return new TransactionContext(FakeConnection.dataSource(script));
    }

    private static @NotNull CrudExecutor executor(
            @NotNull Dialect dialect,
            @NotNull TransactionContext context,
            @NotNull String tableNamePrefix) {
        return new CrudExecutor(dialect, context, tableNamePrefix);
    }

    // --- bind-slot walking: repeated slots, empty-attribute table ------------------------------

    @Test
    @DisplayName(
            "bindSlots() binds a repeated attribute slot to both placeholders with the same value "
                    + "(a dialect whose syntax needs a value twice simply lists that slot twice)")
    void bindSlotsBindsARepeatedAttributeSlotToBothPlaceholders() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        Dialect dialect =
                new ForwardingDialect(new TestDialect()) {
                    @Override
                    public @NotNull DmlStatement insertSql(
                            @NotNull String physicalTableName, @NotNull TableMeta table) {
                        return new DmlStatement(
                                "INSERT INTO "
                                        + physicalTableName
                                        + " (name, name_upper) VALUES (?, ?)",
                                List.of(
                                        new BindSlot.Attribute("name"),
                                        new BindSlot.Attribute("name")));
                    }
                };
        CrudExecutor executor = executor(dialect, transactionContext(script), "");
        ProbeEntity entity = new ProbeEntity(null, "Ada", true);

        executor.save(entity);

        assertThat(script.lastBinds()).containsExactly("Ada", "Ada");
    }

    @Test
    @DisplayName("bindSlots() binds a repeated id slot to both placeholders with the same value")
    void bindSlotsBindsARepeatedIdSlotToBothPlaceholders() {
        Script script = new Script();
        Dialect dialect =
                new ForwardingDialect(new TestDialect()) {
                    @Override
                    public @NotNull DmlStatement updateSql(
                            @NotNull String physicalTableName,
                            @NotNull TableMeta table,
                            @Nullable WherePredicate versionPredicate) {
                        return new DmlStatement(
                                "UPDATE "
                                        + physicalTableName
                                        + " SET name = ? WHERE id = ? OR mirror_id = ?",
                                List.of(
                                        new BindSlot.Attribute("name"),
                                        new BindSlot.Id(),
                                        new BindSlot.Id()));
                    }
                };
        CrudExecutor executor = executor(dialect, transactionContext(script), "");
        ProbeEntity entity = new ProbeEntity(7L, "Grace", false);

        executor.save(entity);

        assertThat(script.lastBinds()).containsExactly("Grace", 7L, 7L);
    }

    @Test
    @DisplayName(
            "save() with an empty-attribute table inserts with no bound values and still writes back "
                    + "the generated id")
    void saveWithEmptyAttributeTableInsertsAndWritesBackGeneratedId() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 55L));
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");
        EmptyAttributeEntity entity = new EmptyAttributeEntity(null);

        executor.save(entity);

        assertThat(entity.id()).isEqualTo(55L);
        assertThat(script.executedSql).containsExactly("INSERT INTO empty_probe () VALUES ()");
        assertThat(script.lastBinds()).isEmpty();
    }

    @Test
    @DisplayName("save() with an empty-attribute table updates by binding only the id")
    void saveWithEmptyAttributeTableUpdatesBindingOnlyId() {
        Script script = new Script();
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");
        EmptyAttributeEntity entity = new EmptyAttributeEntity(3L);

        executor.save(entity);

        assertThat(script.lastBinds()).containsExactly(3L);
    }

    // --- notNull pre-check: the UPDATE branch (the existing oracle pins INSERT only) -----------

    @Test
    @DisplayName("save() UPDATE branch also pre-checks notNull attributes before any SQL is built")
    void saveUpdateChecksNotNullBeforeBuildingSql() {
        Script script = new Script();
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");
        ProbeEntity entity =
                new ProbeEntity(7L, null, true); // id != null -> UPDATE; "name" is notNull

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(ProbeEntity.class.getName())
                .hasMessageContaining("name");
        assertThat(script.executedSql).isEmpty();
    }

    // --- table-name-prefix application on UPDATE/DELETE (the existing oracle pins these with "") -

    @Test
    @DisplayName("save() UPDATE applies the table-name prefix")
    void saveUpdateAppliesTableNamePrefix() {
        Script script = new Script();
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "app_");
        ProbeEntity entity = new ProbeEntity(7L, "Grace", false);

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly(
                        "UPDATE app_adversarial_probe SET name = ?, active = ? WHERE id = ?");
    }

    @Test
    @DisplayName("delete() applies the table-name prefix")
    void deleteAppliesTableNamePrefix() {
        Script script = new Script();
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "app_");
        ProbeEntity entity = new ProbeEntity(9L, "Ada", true);

        executor.delete(entity);

        assertThat(script.executedSql)
                .containsExactly("DELETE FROM app_adversarial_probe WHERE id = ?");
    }

    // --- dialect-misuse defensive fail-fasts inside bindSlots -----------------------------------

    @Test
    @DisplayName(
            "a dialect bug emitting an Attribute slot on a statement with no entity/access "
                    + "(e.g. count()) fails fast with an NPE, not a silent wrong bind")
    void countWithDialectBugEmittingAttributeSlotFailsFastWithNpe() {
        Script script = new Script();
        Dialect dialect =
                new ForwardingDialect(new TestDialect()) {
                    @Override
                    public @NotNull DmlStatement countSql(
                            @NotNull String physicalTableName,
                            @NotNull TableMeta table,
                            @Nullable WherePredicate where) {
                        return new DmlStatement(
                                "SELECT COUNT(*) FROM " + physicalTableName,
                                List.of(new BindSlot.Attribute("name")));
                    }
                };
        CrudExecutor executor = executor(dialect, transactionContext(script), "");

        assertThatThrownBy(() -> executor.count(ProbeEntity.class))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "a dialect bug emitting an Id slot on a statement with no id (e.g. count()) fails fast "
                    + "with an NPE naming the bug, instead of silently binding WHERE id = NULL")
    void countWithDialectBugEmittingIdSlotFailsFastNamingTheBug() {
        Script script = new Script();
        Dialect dialect =
                new ForwardingDialect(new TestDialect()) {
                    @Override
                    public @NotNull DmlStatement countSql(
                            @NotNull String physicalTableName,
                            @NotNull TableMeta table,
                            @Nullable WherePredicate where) {
                        return new DmlStatement(
                                "SELECT COUNT(*) FROM " + physicalTableName,
                                List.of(new BindSlot.Id()));
                    }
                };
        CrudExecutor executor = executor(dialect, transactionContext(script), "");

        assertThatThrownBy(() -> executor.count(ProbeEntity.class))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("BindSlot.Id");
    }

    // --- generated-id boundary value -------------------------------------------------------------

    @Test
    @DisplayName("save() writes back a Long.MAX_VALUE generated id correctly")
    void saveWithNullIdWritesBackLongMaxValueGeneratedId() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", Long.MAX_VALUE));
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");
        ProbeEntity entity = new ProbeEntity(null, "Ada", true);

        executor.save(entity);

        assertThat(entity.id()).isEqualTo(Long.MAX_VALUE);
    }

    // --- resource hygiene: PreparedStatement/ResultSet close on success and on failure ----------

    @Test
    @DisplayName("get() found closes the ResultSet then the PreparedStatement then the connection")
    void getFoundClosesResourcesInOrder() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 3L, "name", "Ada", "active", true));
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");

        executor.get(ProbeEntity.class, 3L);

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open",
                        "resultSet.close",
                        "preparedStatement.close",
                        "connection.close");
    }

    @Test
    @DisplayName("get() not found still closes the ResultSet and the PreparedStatement")
    void getNotFoundClosesResources() {
        Script script = new Script();
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");

        executor.get(ProbeEntity.class, 99L);

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open",
                        "resultSet.close",
                        "preparedStatement.close",
                        "connection.close");
    }

    @Test
    @DisplayName(
            "count() with zero rows returned fails fast, addressed by entity class, and still "
                    + "closes the ResultSet and the PreparedStatement")
    void countWithNoRowsFailsFastAndStillClosesResources() {
        Script script = new Script();
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");

        assertThatThrownBy(() -> executor.count(ProbeEntity.class))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntity.class.getName());

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open",
                        "resultSet.close",
                        "preparedStatement.close",
                        "connection.close");
    }

    @Test
    @DisplayName(
            "save() insert with no generated-key row fails fast, addressed by entity class, and "
                    + "still closes the generated-keys ResultSet and the PreparedStatement")
    void insertWithNoGeneratedKeyRowFailsFastAndStillClosesResources() {
        Script script = new Script(); // generatedKeyRows left empty
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");
        ProbeEntity entity = new ProbeEntity(null, "Ada", true);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ProbeEntity.class.getName())
                .hasMessageContaining("getGeneratedKeys");

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open",
                        "resultSet.close",
                        "preparedStatement.close",
                        "connection.close");
    }

    @Test
    @DisplayName(
            "save() insert wraps a genuine JDBC executeUpdate() failure in a KekropDatabaseException "
                    + "and still closes the PreparedStatement and the connection")
    void saveInsertWrapsJdbcFailureAndStillClosesResources() {
        Script script = new Script();
        script.failOnExecuteUpdate = new SQLException("boom");
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");
        ProbeEntity entity = new ProbeEntity(null, "Ada", true);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class);

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open", "preparedStatement.close", "connection.close")
                .doesNotContain(
                        "resultSet.close"); // executeUpdate() never returned a ResultSet to close
    }

    @Test
    @DisplayName(
            "get() wraps a genuine JDBC executeQuery() failure in a KekropDatabaseException and "
                    + "still closes the PreparedStatement and the connection")
    void getWrapsJdbcQueryFailureAndStillClosesResources() {
        Script script = new Script();
        script.failOnExecuteQuery = new SQLException("boom");
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");

        assertThatThrownBy(() -> executor.get(ProbeEntity.class, 1L))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(SQLException.class);

        assertThat(script.events)
                .containsSubsequence(
                        "connection.open", "preparedStatement.close", "connection.close");
    }

    // --- transaction interaction: bound-connection reuse, rollback on executor fail-fast --------

    @Test
    @DisplayName(
            "two CrudExecutor calls issued inside one bound transaction share exactly one physical "
                    + "connection")
    void twoCallsInsideOneTransactionShareOnePhysicalConnection() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 5L));
        TransactionContext context = transactionContext(script);
        CrudExecutor executor = executor(new TestDialect(), context, "");

        Long total =
                context.transaction(() ->
                        executor.count(ProbeEntity.class) + executor.count(ProbeEntity.class));

        assertThat(total).isEqualTo(10L);
        assertThat(script.connectionsIssued).isEqualTo(1);
        assertThat(script.executedSql).hasSize(2);
    }

    @Test
    @DisplayName(
            "the same two CrudExecutor calls issued outside any transaction each borrow their own "
                    + "physical connection")
    void twoCallsOutsideATransactionEachBorrowTheirOwnConnection() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 5L));
        CrudExecutor executor = executor(new TestDialect(), transactionContext(script), "");

        executor.count(ProbeEntity.class);
        executor.count(ProbeEntity.class);

        assertThat(script.connectionsIssued).isEqualTo(2);
    }

    @Test
    @DisplayName(
            "a CrudExecutor fail-fast (affected-rows == 0) partway through a bound transaction rolls "
                    + "back the shared connection and propagates unchanged, without ever committing")
    void executorFailFastMidTransactionRollsBackTheSharedConnection() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 1L));
        script.updateCount = 0; // the update below will report 0 affected rows
        TransactionContext context = transactionContext(script);
        CrudExecutor executor = executor(new TestDialect(), context, "");
        ProbeEntity entity = new ProbeEntity(7L, "Grace", false);

        assertThatThrownBy(() ->
                        context.transaction(() -> {
                            executor.count(
                                    ProbeEntity
                                            .class); // succeeds first, on the same bound connection
                            executor.save(
                                    entity); // id != null -> UPDATE, reports 0 affected rows ->
                            // fails fast
                            return null;
                        }))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("7");

        assertThat(script.connectionsIssued)
                .isEqualTo(1); // one shared connection for the whole transaction
        assertThat(script.events)
                .contains("connection.rollback")
                .doesNotContain("connection.commit");
    }

    // --- constructor null-safety --------------------------------------
    // Every method-level null-argument fail-fast is pinned elsewhere in this suite /
    // CrudExecutorTest,
    // but the entry point that builds a CrudExecutor in the first place — its own constructor's
    // three
    // Objects.requireNonNull guards — had no test anywhere.

    @Test
    @DisplayName("constructor rejects a null dialect")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void constructorRejectsNullDialect() {
        TransactionContext context = transactionContext(new Script());

        assertThatThrownBy(() -> new CrudExecutor(null, context, ""))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("dialect");
    }

    @Test
    @DisplayName("constructor rejects a null transactionContext")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void constructorRejectsNullTransactionContext() {
        assertThatThrownBy(() -> new CrudExecutor(new TestDialect(), null, ""))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("transactionContext");
    }

    @Test
    @DisplayName("constructor rejects a null tableNamePrefix")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void constructorRejectsNullTableNamePrefix() {
        TransactionContext context = transactionContext(new Script());

        assertThatThrownBy(() -> new CrudExecutor(new TestDialect(), context, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("tableNamePrefix");
    }
}

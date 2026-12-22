package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropConstraintViolationException;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropRowNotFoundException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-ACCESS-2, DATABASE-CORE-CRUD-2, DATABASE-CORE-CRUD-4, DATABASE-CORE-CRUD-5,
// DATABASE-CORE-CRUD-6, DATABASE-CORE-CRUD-7, DATABASE-CORE-CRUD-8, DATABASE-CORE-CRUD-9,
// DATABASE-CONTROLLER-3.
/**
 * Bucket-A contract oracle for {@link CrudExecutor}, pinning the contract: {@code
 * save}'s insert/update branch on {@code id == null}, the generated-key write-back, full-row
 * UPDATE, the by-id affected-rows fail-fasts, the {@code notNull} pre-check,
 * table-name-prefix application, and {@code get}/{@code count}. Runs against the fake
 * JDBC layer in this package — no real JDBC driver — through a real {@link TestDialect} and {@link
 * TestEntityAccess}, never Mockito (these are not infrastructure boundaries in the sense the project's
 * Mockito-limits rule means, and a real hand-written fake is cheaper and more transparent here).
 */
@DisplayName("CrudExecutor contract")
class CrudExecutorTest {

    private static final TableMeta META =
            new TableMeta(
                    "test_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null),
                            new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(TestEntity.class, META);
        EntityRegistry.registerAccess(TestEntity.class, new TestEntityAccess());
    }

    private static @NotNull CrudExecutor executor(
            @NotNull String tableNamePrefix, @NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        return new CrudExecutor(new TestDialect(), transactionContext, tableNamePrefix);
    }

    @Test
    @DisplayName(
            "save() with id() == null inserts, obtains the generated key via getGeneratedKeys(), "
                    + "and writes it back into the entity")
    void saveWithNullIdInsertsAndWritesBackGeneratedId() {
        Script script = new Script();
        // Simulates PgJDBC rewriting RETURN_GENERATED_KEYS into a multi-column `RETURNING *`, with
        // the
        // generated id NOT the first physical column — a LinkedHashMap fixes the iteration order so
        // a
        // regression to positional reading (keys.getLong(1)) fails this test deterministically
        // instead
        // of passing by accident.
        Map<String, Object> generatedKeyRow = new LinkedHashMap<>();
        generatedKeyRow.put("name", "Ada");
        generatedKeyRow.put("active", true);
        generatedKeyRow.put("id", 42L);
        script.generatedKeyRows.add(generatedKeyRow);
        CrudExecutor executor = executor("app_", script);
        TestEntity entity = new TestEntity(null, "Ada", true);

        executor.save(entity);

        assertThat(entity.id()).isEqualTo(42L);
        assertThat(script.executedSql)
                .containsExactly("INSERT INTO app_test_entity (name, active) VALUES (?, ?)");
        assertThat(script.lastBinds()).containsExactly("Ada", true);
    }

    @Test
    @DisplayName(
            "save() insert binds a null nullable attribute as a typed NULL via setNull, not untyped "
                    + "setObject(index, null)")
    void saveInsertBindsNullNullableAttributeAsTypedNull() {
        Script script = new Script();
        Map<String, Object> generatedKeyRow = new LinkedHashMap<>();
        generatedKeyRow.put("id", 42L);
        script.generatedKeyRows.add(generatedKeyRow);
        CrudExecutor executor = executor("", script);
        // "active" (ColumnType.BOOL) is nullable — this is the value == null branch of bindSlots.
        TestEntity entity = new TestEntity(null, "Ada", null);

        executor.save(entity);

        assertThat(script.lastBinds()).containsExactly("Ada", new NullBind(Types.BOOLEAN));
    }

    @Test
    @DisplayName("save() with id() != null issues a full-row UPDATE by id")
    void saveWithNonNullIdUpdates() {
        Script script = new Script();
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(7L, "Grace", false);

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly("UPDATE test_entity SET name = ?, active = ? WHERE id = ?");
        assertThat(script.lastBinds()).containsExactly("Grace", false, 7L);
    }

    @Test
    @DisplayName("save() UPDATE affecting 0 rows fails fast, addressed by entity class and id")
    void saveUpdateAffectingZeroRowsFailsFast() {
        Script script = new Script();
        script.updateCount = 0;
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(7L, "Grace", false);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TestEntity.class.getName())
                .hasMessageContaining("7");
    }

    @Test
    @DisplayName("save() pre-checks notNull attributes before any SQL is built or executed")
    void saveChecksNotNullBeforeBuildingSql() {
        Script script = new Script();
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(null, null, true); // "name" is notNull

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining(TestEntity.class.getName())
                .hasMessageContaining("name");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("delete() on a persisted entity deletes by id")
    void deletePersistedEntity() {
        Script script = new Script();
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(9L, "Ada", true);

        executor.delete(entity);

        assertThat(script.executedSql).containsExactly("DELETE FROM test_entity WHERE id = ?");
        assertThat(script.lastBinds()).containsExactly(9L);
    }

    @Test
    @DisplayName(
            "delete() DELETE affecting 0 rows throws KekropRowNotFoundException, carrying the "
                    + "right entity class and id")
    void deleteAffectingZeroRowsFailsFast() {
        Script script = new Script();
        script.updateCount = 0;
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(9L, "Ada", true);

        assertThatThrownBy(() -> executor.delete(entity))
                .isInstanceOfSatisfying(
                        KekropRowNotFoundException.class,
                        e -> {
                            assertThat(e.entityClass()).isEqualTo(TestEntity.class);
                            assertThat(e.id()).isEqualTo(9L);
                        })
                .hasMessageContaining(TestEntity.class.getName())
                .hasMessageContaining("9");
    }

    @Test
    @DisplayName("delete() on a never-persisted entity (id() == null) fails fast, no SQL executed")
    void deleteNeverPersistedEntityFailsFast() {
        Script script = new Script();
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(null, "Ada", true);

        assertThatThrownBy(() -> executor.delete(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .isNotInstanceOf(KekropRowNotFoundException.class)
                .hasMessageContaining(TestEntity.class.getName());
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("deleteIfExists() on a persisted entity deletes by id and returns true")
    void deleteIfExistsAffectingOneRowReturnsTrue() {
        Script script = new Script();
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(9L, "Ada", true);

        boolean result = executor.deleteIfExists(entity);

        assertThat(result).isTrue();
        assertThat(script.executedSql).containsExactly("DELETE FROM test_entity WHERE id = ?");
        assertThat(script.lastBinds()).containsExactly(9L);
    }

    @Test
    @DisplayName(
            "deleteIfExists() DELETE affecting 0 rows returns false and constructs no exception")
    void deleteIfExistsAffectingZeroRowsReturnsFalse() {
        Script script = new Script();
        script.updateCount = 0;
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(9L, "Ada", true);

        boolean result = executor.deleteIfExists(entity);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName(
            "deleteIfExists() on a never-persisted entity (id() == null) throws, does not return "
                    + "false")
    void deleteIfExistsNeverPersistedEntityFailsFast() {
        Script script = new Script();
        CrudExecutor executor = executor("", script);
        TestEntity entity = new TestEntity(null, "Ada", true);

        assertThatThrownBy(() -> executor.deleteIfExists(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .isNotInstanceOf(KekropRowNotFoundException.class)
                .hasMessageContaining(TestEntity.class.getName());
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "get() found returns a materialized entity, binding id and applying the table-name prefix")
    void getFoundReturnsMaterializedEntity() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 3L, "name", "Ada", "active", true));
        CrudExecutor executor = executor("app_", script);

        Optional<TestEntity> found = executor.get(TestEntity.class, 3L);

        assertThat(found).isPresent();
        assertThat(found.orElseThrow().id()).isEqualTo(3L);
        assertThat(found.orElseThrow().name()).isEqualTo("Ada");
        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM app_test_entity WHERE id = ?");
        assertThat(script.lastBinds()).containsExactly(3L);
    }

    @Test
    @DisplayName("get() not found returns empty")
    void getNotFoundReturnsEmpty() {
        Script script = new Script();
        CrudExecutor executor = executor("", script);

        Optional<TestEntity> found = executor.get(TestEntity.class, 99L);

        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName(
            "count() returns the row count from the dialect's countSql, applying the table-name prefix")
    void countReturnsRowCount() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 5L));
        CrudExecutor executor = executor("app_", script);

        long count = executor.count(TestEntity.class);

        assertThat(count).isEqualTo(5L);
        assertThat(script.executedSql).containsExactly("SELECT COUNT(*) FROM app_test_entity");
    }

    @Test
    @DisplayName(
            "FakePreparedStatement rejects a parameter index that would leave a gap, instead of "
                    + "padding it with a bare null")
    void fakePreparedStatementRejectsGappedParameterIndex() throws SQLException {
        try (PreparedStatement ps = FakePreparedStatement.create("SELECT 1", new Script())) {
            assertThatThrownBy(() -> ps.setObject(3, "value"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("3");
        }
    }
}

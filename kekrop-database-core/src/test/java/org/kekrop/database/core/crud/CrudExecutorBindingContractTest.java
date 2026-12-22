package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.dialect.BindSlot;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DmlStatement;
import org.kekrop.database.core.dialect.WherePredicate;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-CRUD-2, DATABASE-CORE-CRUD-7, DATABASE-CORE-CRUD-9, DATABASE-CORE-CRUD-10,
// DATABASE-TYPE-16.
/**
 * Pins the binding and failure contract of {@link CrudExecutor}: DATABASE-CORE-CRUD-10 (typed binding of
 * every {@link ColumnType}, null and non-null), DATABASE-CORE-CRUD-12 (the executor binds exactly the slots
 * the dialect lists and a dialect bug fails fast), DATABASE-CORE-CRUD-13 (JDBC failures wrapped with the
 * cause retained on every statement kind), DATABASE-CORE-LOCKING-2 (a table with no {@code version}
 * attribute never touches the version hooks) and DATABASE-CORE-HOOKS-3 (reads refresh the snapshot and run
 * no {@code before*} hook).
 */
@DisplayName("CrudExecutor binding, dialect-bug and hook contract")
class CrudExecutorBindingContractTest {

    private enum Status {
        OPEN,
        CLOSED
    }

    private static final class BindingEntity implements KekropEntity {
        private @Nullable Long id;
        private final Map<String, Object> values = new HashMap<>();

        BindingEntity(@Nullable Long id) {
            this.id = id;
        }

        BindingEntity with(@NotNull String attribute, @Nullable Object value) {
            values.put(attribute, value);
            return this;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    /** Records hook traffic and fails loudly if the version hooks are ever reached. */
    private static final class BindingAccess implements EntityAccess<BindingEntity> {
        final List<String> calls = new ArrayList<>();

        @Override
        public @Nullable Object attributeValue(
                @NotNull BindingEntity entity, @NotNull String attributeName) {
            return entity.values.get(attributeName);
        }

        @Override
        public void writeId(@NotNull BindingEntity entity, long id) {
            entity.id = id;
        }

        @Override
        public @Nullable Long versionValue(@NotNull BindingEntity entity) {
            throw new AssertionError(
                    "versionValue must never be called for a table without a version attribute");
        }

        @Override
        public void writeVersion(@NotNull BindingEntity entity, long version) {
            throw new AssertionError(
                    "writeVersion must never be called for a table without a version attribute");
        }

        @Override
        public @NotNull BindingEntity fromRow(@NotNull ResultSet row) throws SQLException {
            return new BindingEntity((Long) row.getObject("id"));
        }

        @Override
        public void beforeInsert(@NotNull BindingEntity entity) {
            calls.add("beforeInsert");
        }

        @Override
        public void beforeUpdate(@NotNull BindingEntity entity, @Nullable BindingEntity snapshot) {
            calls.add("beforeUpdate");
        }

        @Override
        public void beforeDelete(@NotNull BindingEntity entity) {
            calls.add("beforeDelete");
        }

        @Override
        public void refreshSnapshot(@NotNull BindingEntity entity) {
            calls.add("refreshSnapshot");
        }
    }

    private static final BindingAccess ACCESS = new BindingAccess();

    private static final TableMeta META =
            new TableMeta(
                    "binding_contract",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("s", ColumnType.STRING, 255, -1, -1, false, null),
                            new AttributeMeta("t", ColumnType.TEXT, -1, -1, -1, false, null),
                            new AttributeMeta("i", ColumnType.INT, -1, -1, -1, false, null),
                            new AttributeMeta("l", ColumnType.LONG, -1, -1, -1, false, null),
                            new AttributeMeta("b", ColumnType.BOOL, -1, -1, -1, false, null),
                            new AttributeMeta("d", ColumnType.DECIMAL, -1, 19, 4, false, null),
                            new AttributeMeta("ts", ColumnType.TIMESTAMP, -1, -1, -1, false, null),
                            new AttributeMeta("dt", ColumnType.DATE, -1, -1, -1, false, null),
                            new AttributeMeta(
                                    "e", ColumnType.ENUM, 255, -1, -1, false, null, Status.class),
                            new AttributeMeta("j", ColumnType.JSONB, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(BindingEntity.class, META);
        EntityRegistry.registerAccess(BindingEntity.class, ACCESS);
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        return executor(new TestDialect(), script);
    }

    private static @NotNull CrudExecutor executor(
            @NotNull Dialect dialect, @NotNull Script script) {
        return new CrudExecutor(
                dialect, new TransactionContext(FakeConnection.dataSource(script)), "");
    }

    /** A {@link TestDialect} whose named methods are replaced by the given answers. */
    private static @NotNull Dialect dialectOverriding(
            @NotNull Map<String, Function<Object[], Object>> overrides) {
        Dialect delegate = new TestDialect();
        return (Dialect)
                Proxy.newProxyInstance(
                        Dialect.class.getClassLoader(),
                        new Class<?>[] {Dialect.class},
                        (proxy, method, args) -> {
                            Function<Object[], Object> override = overrides.get(method.getName());
                            if (override != null) {
                                return override.apply(args);
                            }
                            return invoke(delegate, method, args);
                        });
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    // --- CRUD-10: typed binding
    // ------------------------------------------------------------------------

    @Test
    @DisplayName(
            "a null attribute value binds through setNull with the java.sql.Types code of every ColumnType")
    void nullBindsAsATypedNullForEveryColumnType() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));

        executor(script).save(new BindingEntity(null));

        assertThat(script.lastBinds())
                .containsExactly(
                        new NullBind(Types.VARCHAR),
                        new NullBind(Types.LONGVARCHAR),
                        new NullBind(Types.INTEGER),
                        new NullBind(Types.BIGINT),
                        new NullBind(Types.BOOLEAN),
                        new NullBind(Types.DECIMAL),
                        new NullBind(Types.TIMESTAMP),
                        new NullBind(Types.DATE),
                        new NullBind(Types.VARCHAR),
                        new NullBind(Types.OTHER));
        assertThat(script.setObjectSqlTypes).isEmpty();
    }

    @Test
    @DisplayName(
            "a non-null value binds through the three-argument setObject with its logical SQL type, an "
                    + "Instant as a Timestamp and an enum as its name")
    void nonNullBindsWithItsLogicalSqlTypeAndConvertedShape() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        Instant instant = Instant.parse("2026-01-02T03:04:05.123456Z");
        BindingEntity entity =
                new BindingEntity(null)
                        .with("s", "str")
                        .with("t", "text")
                        .with("i", 7)
                        .with("l", 8L)
                        .with("b", true)
                        .with("d", new BigDecimal("1.2500"))
                        .with("ts", instant)
                        .with("dt", LocalDate.of(2026, 1, 2))
                        .with("e", Status.CLOSED)
                        .with("j", "{\"a\": 1}");

        executor(script).save(entity);

        assertThat(script.lastBinds())
                .containsExactly(
                        "str",
                        "text",
                        7,
                        8L,
                        true,
                        new BigDecimal("1.2500"),
                        Timestamp.from(instant),
                        LocalDate.of(2026, 1, 2),
                        "CLOSED",
                        "{\"a\": 1}");
        assertThat(script.setObjectSqlTypes)
                .containsExactly(
                        Types.VARCHAR,
                        Types.LONGVARCHAR,
                        Types.INTEGER,
                        Types.BIGINT,
                        Types.BOOLEAN,
                        Types.DECIMAL,
                        Types.TIMESTAMP,
                        Types.DATE,
                        Types.VARCHAR,
                        Types.OTHER);
    }

    // --- CRUD-12: the executor binds exactly the slots the dialect lists
    // ---------------------------------

    private static Dialect countListing(BindSlot... slots) {
        return dialectOverriding(
                Map.of(
                        "countSql",
                        args ->
                                new DmlStatement(
                                        "SELECT COUNT(*) FROM binding_contract", List.of(slots))));
    }

    @Test
    @DisplayName(
            "a Limit or Offset slot without a page throws NullPointerException naming the slot and statement")
    void limitAndOffsetSlotsWithoutAPageFailFast() {
        assertThatThrownBy(() ->
                        executor(countListing(new BindSlot.Limit()), new Script())
                                .count(BindingEntity.class))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("BindSlot.Limit")
                .hasMessageContaining("SELECT COUNT(*) FROM binding_contract");
        assertThatThrownBy(() ->
                        executor(countListing(new BindSlot.Offset()), new Script())
                                .count(BindingEntity.class))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("BindSlot.Offset")
                .hasMessageContaining("SELECT COUNT(*) FROM binding_contract");
    }

    @Test
    @DisplayName(
            "a WhereValue or WhereArray slot without a where-filter throws NullPointerException naming "
                    + "the slot and statement")
    void whereSlotsWithoutAFilterFailFast() {
        assertThatThrownBy(() ->
                        executor(countListing(new BindSlot.WhereValue(0)), new Script())
                                .count(BindingEntity.class))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("BindSlot.WhereValue")
                .hasMessageContaining("SELECT COUNT(*) FROM binding_contract");
        assertThatThrownBy(() ->
                        executor(
                                        countListing(
                                                new BindSlot.WhereArray(
                                                        List.of(0), ColumnType.LONG, "int8")),
                                        new Script())
                                .count(BindingEntity.class))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("BindSlot.WhereArray")
                .hasMessageContaining("SELECT COUNT(*) FROM binding_contract");
    }

    @Test
    @DisplayName(
            "an Attribute slot without an entity throws NullPointerException whose message is only the bare "
                    + "parameter name, naming no statement")
    void attributeSlotWithoutAnEntityFailsFastWithTheBareParameterName() {
        assertThatThrownBy(() ->
                        executor(countListing(new BindSlot.Attribute("s")), new Script())
                                .count(BindingEntity.class))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("entity");
    }

    @Test
    @DisplayName(
            "an Attribute slot naming an attribute absent from TableMeta throws IllegalStateException")
    void attributeSlotNamingAnUnknownAttributeFailsWithIllegalState() {
        Dialect dialect =
                dialectOverriding(
                        Map.of(
                                "insertSql",
                                args ->
                                        new DmlStatement(
                                                "INSERT INTO binding_contract (ghost) VALUES (?)",
                                                List.of(new BindSlot.Attribute("ghost")))));

        assertThatThrownBy(() -> executor(dialect, new Script()).save(new BindingEntity(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ghost");
    }

    @Test
    @DisplayName(
            "a where index out of bounds surfaces as the IndexOutOfBoundsException of List.get")
    void whereIndexOutOfBoundsIsNotWrapped() {
        Dialect dialect =
                dialectOverriding(
                        Map.of(
                                "countSql",
                                args ->
                                        new DmlStatement(
                                                "SELECT COUNT(*) FROM binding_contract WHERE x = ?",
                                                List.of(new BindSlot.WhereValue(3)))));
        ResolvedWhere where = new ResolvedWhere(new WherePredicate.IsNull("x"), List.of("only"));

        assertThatThrownBy(() -> executor(dialect, new Script()).count(BindingEntity.class, where))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    @DisplayName(
            "a WhereValue slot whose index no comparison or IN leaf owns fails with IllegalStateException")
    void whereValueSlotWithoutAnOwningLeafFailsWithIllegalState() {
        Dialect dialect =
                dialectOverriding(
                        Map.of(
                                "countSql",
                                args ->
                                        new DmlStatement(
                                                "SELECT COUNT(*) FROM binding_contract WHERE x IS NULL AND y = ?",
                                                List.of(new BindSlot.WhereValue(0)))));
        // IsNull owns no bind value, so index 0 of the value list has no ColumnType to bind it
        // with.
        ResolvedWhere where = new ResolvedWhere(new WherePredicate.IsNull("x"), List.of("orphan"));

        assertThatThrownBy(() -> executor(dialect, new Script()).count(BindingEntity.class, where))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WhereValue(0)");
    }

    // --- CRUD-13: JDBC failures are wrapped with the cause retained
    // --------------------------------------

    @Test
    @DisplayName(
            "a SQLException in UPDATE, DELETE, count and list becomes a KekropDatabaseException with the "
                    + "cause retained")
    void jdbcFailuresOfEveryStatementKindAreWrappedWithTheCause() {
        SQLException boom = new SQLException("boom");

        Script update = new Script();
        update.failOnExecuteUpdate = boom;
        assertThatThrownBy(() -> executor(update).save(new BindingEntity(5L)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCause(boom);

        Script delete = new Script();
        delete.failOnExecuteUpdate = boom;
        assertThatThrownBy(() -> executor(delete).delete(new BindingEntity(5L)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCause(boom);

        Script count = new Script();
        count.failOnExecuteQuery = boom;
        assertThatThrownBy(() -> executor(count).count(BindingEntity.class))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCause(boom);

        Script list = new Script();
        list.failOnExecuteQuery = boom;
        assertThatThrownBy(() -> new TableController<>(BindingEntity.class, executor(list)).fetch())
                .isInstanceOf(KekropDatabaseException.class)
                .hasCause(boom);
    }

    // --- LOCKING-2: no version attribute, no version hooks
    // -----------------------------------------------

    @Test
    @DisplayName(
            "a table without a version attribute inserts and updates without ever calling versionValue "
                    + "or writeVersion")
    void aTableWithoutAVersionAttributeNeverTouchesTheVersionHooks() {
        Script insert = new Script();
        insert.generatedKeyRows.add(Map.of("id", 1L));
        executor(insert).save(new BindingEntity(null));

        Script update = new Script();
        executor(update).save(new BindingEntity(1L));

        assertThat(insert.executedSql).hasSize(1);
        assertThat(update.executedSql).hasSize(1);
    }

    // --- HOOKS-3: reads refresh the snapshot and never run a before* hook
    // ----------------------------------

    @Test
    @DisplayName("list() and fetchPage() call refreshSnapshot per row and never a before* hook")
    void listAndFetchPageOnlyRefreshTheSnapshot() {
        ACCESS.calls.clear();
        Script list = new Script();
        list.queryRows.add(Map.of("id", 1L));
        list.queryRows.add(Map.of("id", 2L));
        new TableController<>(BindingEntity.class, executor(list)).fetch();

        assertThat(ACCESS.calls).containsExactly("refreshSnapshot", "refreshSnapshot");

        ACCESS.calls.clear();
        Script page = new Script();
        page.queryRows.add(Map.of("id", 3L, "kekrop_count_total", 1L));
        new TableController<>(BindingEntity.class, executor(page)).fetchPage(0, 5);

        assertThat(ACCESS.calls).containsExactly("refreshSnapshot");
    }

    // --- CRUD-2, CRUD-7, CRUD-9
    // -------------------------------------------------------------------------

    @Test
    @DisplayName(
            "INSERT asks for the generated key by the column name id, with no RETURNING clause")
    void insertRequestsTheGeneratedKeyByTheIdColumnName() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 9L));
        BindingEntity entity = new BindingEntity(null);

        executor(script).save(entity);

        assertThat(script.generatedKeyColumns).containsExactly(List.of("id"));
        assertThat(script.executedSql.getFirst()).doesNotContainIgnoringCase("returning");
        assertThat(entity.id()).isEqualTo(9L);
    }

    @Test
    @DisplayName(
            "an UPDATE affecting zero rows throws KekropOptimisticLockException, never the not-found "
                    + "exception, even on a table without a version attribute")
    void updateAffectingZeroRowsThrowsOptimisticLockException() {
        Script script = new Script();
        script.updateCount = 0;

        assertThatThrownBy(() -> executor(script).save(new BindingEntity(7L)))
                .isInstanceOfSatisfying(
                        org.kekrop.database.KekropOptimisticLockException.class,
                        e -> {
                            assertThat(e.entityClass()).isEqualTo(BindingEntity.class);
                            assertThat(e.id()).isEqualTo(7L);
                        })
                .isNotInstanceOf(org.kekrop.database.KekropRowNotFoundException.class);
    }

    @Test
    @DisplayName("list and fetchPage use the physical name with the configured prefix")
    void listAndFetchPageApplyTheConfiguredPrefix() {
        Script list = new Script();
        new TableController<>(
                        BindingEntity.class,
                        new CrudExecutor(
                                new TestDialect(),
                                new TransactionContext(FakeConnection.dataSource(list)),
                                "app_"))
                .fetch();

        assertThat(list.executedSql)
                .containsExactly("SELECT * FROM app_binding_contract ORDER BY id ASC");

        Script page = new Script();
        page.queryRows.add(Map.of("id", 1L, "kekrop_count_total", 1L));
        new TableController<>(
                        BindingEntity.class,
                        new CrudExecutor(
                                new TestDialect(),
                                new TransactionContext(FakeConnection.dataSource(page)),
                                "app_"))
                .fetchPage(0, 5);

        assertThat(page.executedSql.getFirst()).contains("FROM app_binding_contract");
    }
}

package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropQuery;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.SortDirection;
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
import org.kekrop.paging.KekropPage;
import org.kekrop.paging.KekropPagingException;

// Pins DATABASE-CORE-CRUD-15, DATABASE-CORE-QUERY-2, DATABASE-CORE-QUERY-3, DATABASE-CORE-QUERY-4,
// DATABASE-CORE-QUERY-6, DATABASE-CORE-QUERY-7, DATABASE-CORE-QUERY-8, DATABASE-CORE-QUERY-14,
// DATABASE-CORE-WHERE-12, DATABASE-CORE-EXTERNALID-5, DATABASE-QUERY-2, DATABASE-QUERY-3,
// DATABASE-QUERY-4,
// DATABASE-QUERY-6, DATABASE-QUERY-7, DATABASE-QUERY-10, DATABASE-QUERY-11, DATABASE-QUERY-12,
// DATABASE-QUERY-13, DATABASE-QUERY-15.
/**
 * Bucket-A contract oracle for {@link TableController}, pinning the outcome: {@link
 * TableController#get}/{@link TableController#count} are exactly {@link CrudExecutor#get}/{@link
 * CrudExecutor#count} for the bound entity class. Uses its own dedicated probe entity/access — distinct
 * from {@link TestEntity} — since {@link EntityRegistry} is static, process-wide state and registering
 * the same class twice (once per test class) would fail fast as a duplicate registration.
 */
@DisplayName("TableController contract")
class TableControllerTest {

    private static final class ControllerProbeEntity implements KekropEntity {
        private @Nullable Long id;

        private ControllerProbeEntity(@Nullable Long id) {
            this.id = id;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    private static final class ControllerProbeAccess
            implements EntityAccess<ControllerProbeEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull ControllerProbeEntity entity, @NotNull String attributeName) {
            throw new UnsupportedOperationException(
                    "not exercised: this probe table has no attributes");
        }

        @Override
        public void writeId(@NotNull ControllerProbeEntity entity, long id) {
            entity.id = id;
        }

        @Override
        public @NotNull ControllerProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            return new ControllerProbeEntity((Long) row.getObject("id"));
        }

        @Override
        public @Nullable Long versionValue(@NotNull ControllerProbeEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this probe table has no attributes");
        }

        @Override
        public void writeVersion(@NotNull ControllerProbeEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this probe table has no attributes");
        }
    }

    private static final TableMeta META =
            new TableMeta("probe", SchemaMode.MANAGED, List.of(), List.of());

    /** Dedicated entity/access for the paged read chain — has a "name" attribute to sort. */
    private static final class ReadChainProbeEntity implements KekropEntity {
        private @Nullable Long id;
        private final @Nullable String name;

        private ReadChainProbeEntity(@Nullable Long id, @Nullable String name) {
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
    }

    private static final class ReadChainProbeAccess implements EntityAccess<ReadChainProbeEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull ReadChainProbeEntity entity, @NotNull String attributeName) {
            throw new UnsupportedOperationException("not exercised: the read chain never writes");
        }

        @Override
        public void writeId(@NotNull ReadChainProbeEntity entity, long id) {
            entity.id = id;
        }

        @Override
        public @NotNull ReadChainProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            return new ReadChainProbeEntity(
                    (Long) row.getObject("id"), (String) row.getObject("name"));
        }

        @Override
        public @Nullable Long versionValue(@NotNull ReadChainProbeEntity entity) {
            throw new UnsupportedOperationException("not exercised: the read chain never writes");
        }

        @Override
        public void writeVersion(@NotNull ReadChainProbeEntity entity, long version) {
            throw new UnsupportedOperationException("not exercised: the read chain never writes");
        }
    }

    private static final TableMeta READ_CHAIN_META =
            new TableMeta(
                    "read_chain_probe",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null),
                            new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, false, null),
                            new AttributeMeta("score", ColumnType.INT, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(ControllerProbeEntity.class, META);
        EntityRegistry.registerAccess(ControllerProbeEntity.class, new ControllerProbeAccess());

        EntityRegistry.register(ReadChainProbeEntity.class, READ_CHAIN_META);
        EntityRegistry.registerAccess(ReadChainProbeEntity.class, new ReadChainProbeAccess());
        EntityRegistry.registerFieldNames(
                ReadChainProbeEntity.class,
                Map.of("name", "name", "active", "active", "score", "score"));
    }

    private static @NotNull TableController<ControllerProbeEntity> controller(
            @NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        CrudExecutor executor = new CrudExecutor(new TestDialect(), transactionContext, "");
        return new TableController<>(ControllerProbeEntity.class, executor);
    }

    private static @NotNull TableController<ReadChainProbeEntity> readChainController(
            @NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        CrudExecutor executor = new CrudExecutor(new TestDialect(), transactionContext, "");
        return new TableController<>(ReadChainProbeEntity.class, executor);
    }

    @Test
    @DisplayName("get() delegates to CrudExecutor.get(), returning a materialized entity")
    void getDelegatesToExecutor() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 11L));

        Optional<ControllerProbeEntity> found = controller(script).get(11L);

        assertThat(found).isPresent();
        assertThat(found.orElseThrow().id()).isEqualTo(11L);
        assertThat(script.executedSql).containsExactly("SELECT * FROM probe WHERE id = ?");
    }

    @Test
    @DisplayName(
            "getByExternalId() delegates to CrudExecutor.getByExternalId() — the real override "
                    + "behind KekropTableController's own transitional default: a table with no "
                    + "external_id column reaches CrudExecutor's own flag-off fail-fast, proving the call was "
                    + "actually routed there and not left on the interface's throwing default")
    void getByExternalIdDelegatesToExecutor() {
        Script script = new Script();

        assertThatThrownBy(() -> controller(script).getByExternalId("any"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ControllerProbeEntity.class.getName());
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("count() delegates to CrudExecutor.count()")
    void countDelegatesToExecutor() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 3L));

        assertThat(controller(script).count()).isEqualTo(3L);
        assertThat(script.executedSql).containsExactly("SELECT COUNT(*) FROM probe");
    }

    // --- paged read chain: happy path ----------------------------------------------

    @Test
    @DisplayName(
            "fetch() with no chain calls lists the whole table, sorted by id ASC (the determinism "
                    + "rule applied with no explicit sortedBy())")
    void fetchWithNoChainCallsListsWholeTableSortedById() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 1L, "name", "alice"));
        script.queryRows.add(Map.of("id", 2L, "name", "bob"));

        List<ReadChainProbeEntity> rows = readChainController(script).fetch();

        assertThat(rows)
                .extracting(ReadChainProbeEntity::id, ReadChainProbeEntity::name)
                .containsExactly(tuple(1L, "alice"), tuple(2L, "bob"));
        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe ORDER BY id ASC");
    }

    @Test
    @DisplayName("sortedBy(field) defaults to ASC and appends id ASC as the tiebreaker")
    void sortedByDefaultsToAscAndAppendsIdTiebreaker() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 1L, "name", "alice"));

        List<ReadChainProbeEntity> rows = readChainController(script).sortedBy("name").fetch();

        assertThat(rows).extracting(ReadChainProbeEntity::name).containsExactly("alice");
        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe ORDER BY name ASC, id ASC");
    }

    @Test
    @DisplayName("sortedBy(field, direction) honors an explicit DESC direction")
    void sortedByHonorsExplicitDirection() {
        Script script = new Script();

        readChainController(script).sortedBy("name", SortDirection.DESC).fetch();

        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe ORDER BY name DESC, id ASC");
    }

    @Test
    @DisplayName("sortedBy(\"id\") is the special framework-owned key and is never double-appended")
    void sortedByIdIsNeverDoubleAppended() {
        Script script = new Script();

        readChainController(script).sortedBy("id", SortDirection.DESC).fetch();

        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe ORDER BY id DESC");
    }

    @Test
    @DisplayName(
            "page(page, size) adds a LIMIT/OFFSET clause with size/offset bound as values, never "
                    + "baked into the SQL text")
    void pageAddsLimitOffsetBoundAsValues() {
        Script script = new Script();

        readChainController(script).page(2, 10).fetch();

        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe ORDER BY id ASC LIMIT ? OFFSET ?");
        assertThat(script.lastBinds()).containsExactly(10L, 20L);
    }

    @Test
    @DisplayName("sortedBy(...).page(...) composes: both the sort and the page restriction apply")
    void sortedByThenPageComposes() {
        Script script = new Script();

        readChainController(script).sortedBy("name").page(0, 5).fetch();

        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT * FROM read_chain_probe ORDER BY name ASC, id ASC LIMIT ? OFFSET ?");
        assertThat(script.lastBinds()).containsExactly(5L, 0L);
    }

    @Test
    @DisplayName("sortedBy() is repeatable: call order is sort-key priority")
    void sortedByIsRepeatableInCallOrder() {
        Script script = new Script();

        readChainController(script).sortedBy("id", SortDirection.DESC).sortedBy("name").fetch();

        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe ORDER BY id DESC, name ASC");
    }

    // --- paged read chain: fail-fast contract ----

    @Test
    @DisplayName("sortedBy() repeated on the same key fails fast, never last-wins")
    void sortedByOnDuplicateKeyFailsFast() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).sortedBy("name").sortedBy("name"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name")
                .hasMessageContaining("already sorted");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "sortedBy() on an unknown field fails fast, listing every known key including \"id\"")
    void sortedByOnUnknownFieldFailsFastListingKnownKeys() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).sortedBy("unknownField"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("unknownField")
                .hasMessageContaining("id")
                .hasMessageContaining("name");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("a second page(...) call on an already-paged chain fails fast, never last-wins")
    void secondPageCallFailsFast() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).page(0, 5).page(1, 5))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("page(...) was already called")
                .hasMessageContaining("page 0")
                .hasMessageContaining("size 5");
        assertThat(script.executedSql).isEmpty();
    }

    // --- adversarial coverage -------------------------------------------------------
    // Note: get took a null-rejecting @NotNull Long id here; since A9 it takes a primitive
    // `long`, which structurally cannot be null, so the former "rejects a null id" test no longer
    // compiles and is removed rather than adapted (the invariant it guarded is now enforced by the
    // type system itself).

    @Test
    @DisplayName("constructor rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void constructorRejectsNullEntityClass() {
        Script script = new Script();
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        CrudExecutor executor = new CrudExecutor(new TestDialect(), transactionContext, "");

        assertThatThrownBy(() -> new TableController<>(null, executor))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("constructor rejects a null executor")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void constructorRejectsNullExecutor() {
        assertThatThrownBy(() -> new TableController<>(ControllerProbeEntity.class, null))
                .isInstanceOf(NullPointerException.class);
    }

    // --- adversarial coverage (paged read chain) ----------------------

    @Test
    @DisplayName(
            "a saved chain prefix is reusable across two independent branches without "
                    + "cross-contamination: extending it twice never lets one branch's step leak into the other")
    void savedChainPrefixIsReusableAcrossBranchesWithoutCrossContamination() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 1L, "name", "alice"));

        KekropQuery<ReadChainProbeEntity> base = readChainController(script).sortedBy("name");
        List<ReadChainProbeEntity> branch1 = base.sortedBy("id", SortDirection.DESC).fetch();
        List<ReadChainProbeEntity> branch2 = base.page(0, 5).fetch();

        assertThat(branch1).extracting(ReadChainProbeEntity::name).containsExactly("alice");
        assertThat(branch2).extracting(ReadChainProbeEntity::name).containsExactly("alice");
        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT * FROM read_chain_probe ORDER BY name ASC, id DESC",
                        "SELECT * FROM read_chain_probe ORDER BY name ASC, id ASC LIMIT ? OFFSET ?");
    }

    @Test
    @DisplayName(
            "page(...) then sortedBy(...) composes exactly like sortedBy(...) then page(...): "
                    + "order of the two step kinds does not matter")
    void pageThenSortedByComposesTheSameAsSortedByThenPage() {
        Script script = new Script();

        readChainController(script).page(0, 5).sortedBy("name").fetch();

        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT * FROM read_chain_probe ORDER BY name ASC, id ASC LIMIT ? OFFSET ?");
        assertThat(script.lastBinds()).containsExactly(5L, 0L);
    }

    @Test
    @DisplayName(
            "a rejected second page(...) call does not corrupt the already-paged chain: the "
                    + "original chain remains usable and its page restriction is unchanged")
    void rejectedSecondPageCallLeavesOriginalChainUsable() {
        Script script = new Script();

        KekropQuery<ReadChainProbeEntity> paged =
                readChainController(script).sortedBy("name").page(0, 5);

        assertThatThrownBy(() -> paged.page(1, 5)).isInstanceOf(KekropDatabaseException.class);

        paged.sortedBy("id", SortDirection.DESC).fetch();
        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT * FROM read_chain_probe ORDER BY name ASC, id DESC LIMIT ? OFFSET ?");
        assertThat(script.lastBinds()).containsExactly(5L, 0L);
    }

    @Test
    @DisplayName(
            "sortedBy() dedup catches a non-adjacent repeated key, not only an immediately "
                    + "repeated call")
    void sortedByCatchesNonAdjacentDuplicateKey() {
        Script script = new Script();

        assertThatThrownBy(() ->
                        readChainController(script)
                                .sortedBy("id", SortDirection.DESC)
                                .sortedBy("name")
                                .sortedBy("id"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id")
                .hasMessageContaining("already sorted");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "sortedBy(\"id\") explicit ASC (the direction overload's default) is never "
                    + "double-appended, mirroring the already-covered DESC case")
    void sortedByIdExplicitAscIsNeverDoubleAppended() {
        Script script = new Script();

        readChainController(script).sortedBy("id").fetch();

        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe ORDER BY id ASC");
    }

    @Test
    @DisplayName("page(page, size) past the end of the table returns an empty list, not an error")
    void pagePastEndOfTableReturnsEmptyList() {
        Script script = new Script();
        // no queryRows configured: the fake ResultSet has zero rows, as if the requested page is
        // past
        // the last row in the table.

        List<ReadChainProbeEntity> rows = readChainController(script).page(50, 20).fetch();

        assertThat(rows).isEmpty();
        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe ORDER BY id ASC LIMIT ? OFFSET ?");
        assertThat(script.lastBinds()).containsExactly(20L, 1000L);
    }

    @Test
    @DisplayName(
            "sortedBy(fieldName) rejects a null fieldName, never reaching the field-to-column "
                    + "resolution")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void sortedByRejectsNullFieldName() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).sortedBy(null))
                .isInstanceOf(NullPointerException.class);
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("sortedBy(fieldName, direction) rejects a null direction")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void sortedByRejectsNullDirection() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).sortedBy("name", null))
                .isInstanceOf(NullPointerException.class);
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "page(page, size) rejects page < 0 through the full chain, not only at the PageSpec "
                    + "unit level")
    void pageViaChainRejectsNegativePage() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).page(-1, 5))
                .isInstanceOf(KekropPagingException.class)
                .hasMessageContaining("-1");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "page(page, size) rejects size < 1 through the full chain, not only at the PageSpec "
                    + "unit level")
    void pageViaChainRejectsSizeBelowOne() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).page(0, 0))
                .isInstanceOf(KekropPagingException.class)
                .hasMessageContaining("0");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "sortedBy(\"id\") never consults the field-to-column map: it works even for an "
                    + "entity with NO field-name map registered at all")
    void sortedByIdWorksOnEntityWithNoFieldNameMapRegistered() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 11L));

        // ControllerProbeEntity is registered for TableMeta/EntityAccess (see registerEntity()) but
        // NEVER via EntityRegistry.registerFieldNames() — the special "id" key must still resolve.
        List<ControllerProbeEntity> rows = controller(script).sortedBy("id").fetch();

        assertThat(rows).extracting(ControllerProbeEntity::id).containsExactly(11L);
        assertThat(script.executedSql).containsExactly("SELECT * FROM probe ORDER BY id ASC");
    }

    @Test
    @DisplayName(
            "sortedBy(fieldName) on an entity with NO field-name map registered fails fast with "
                    + "EntityRegistry's own message, not an NPE or a ReadQuery-level \"unknown field\" message")
    void sortedByOnNonIdFieldFailsFastWhenNoFieldNameMapRegistered() {
        Script script = new Script();

        assertThatThrownBy(() -> controller(script).sortedBy("name"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ControllerProbeEntity.class.getName())
                .hasMessageContaining("no field-name map registered");
        assertThat(script.executedSql).isEmpty();
    }

    // --- where-filter: happy path (executor path against the TestDialect fake) ------

    @Test
    @DisplayName(
            "where(eq(...)) renders a WHERE clause and binds the value, composing with the "
                    + "determinism-appended id sort key")
    void whereEqRendersWhereClauseAndBindsValue() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 1L, "name", "alice"));

        List<ReadChainProbeEntity> rows =
                readChainController(script)
                        .where(KekropCondition.field("name").eq("alice"))
                        .fetch();

        assertThat(rows).extracting(ReadChainProbeEntity::name).containsExactly("alice");
        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe WHERE name = ? ORDER BY id ASC");
        assertThat(script.lastBinds()).containsExactly("alice");
    }

    @Test
    @DisplayName("where(...) composes with sortedBy(...)/page(...) in any order before fetch()")
    void whereComposesWithSortedByAndPageInAnyOrder() {
        Script script = new Script();

        readChainController(script)
                .page(0, 5)
                .where(KekropCondition.field("score").gt(10))
                .sortedBy("name")
                .fetch();

        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT * FROM read_chain_probe WHERE score > ? ORDER BY name ASC, id ASC LIMIT ? OFFSET ?");
        assertThat(script.lastBinds()).containsExactly(10, 5L, 0L);
    }

    @Test
    @DisplayName(
            "and/or/not/in/isNull render correctly and bind values in left-to-right tree order")
    void andOrNotInIsNullRenderCorrectlyWithOrderedBinds() {
        Script script = new Script();

        readChainController(script)
                .where(
                        KekropCondition.and(
                                KekropCondition.field("active").eq(true),
                                KekropCondition.or(
                                        KekropCondition.field("name").in("alice", "bob"),
                                        KekropCondition.not(
                                                KekropCondition.field("score").isNull()))))
                .fetch();

        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT * FROM read_chain_probe WHERE (active = ? AND (name IN (?, ?) OR NOT (score IS "
                                + "NULL))) ORDER BY id ASC");
        assertThat(script.lastBinds()).containsExactly(true, "alice", "bob");
    }

    @Test
    @DisplayName("where(...) on the special \"id\" field renders against the surrogate id column")
    void whereOnIdFieldRendersAgainstSurrogateColumn() {
        Script script = new Script();

        readChainController(script).where(KekropCondition.field("id").in(1L, 2L, 3L)).fetch();

        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT * FROM read_chain_probe WHERE id IN (?, ?, ?) ORDER BY id ASC");
        assertThat(script.lastBinds()).containsExactly(1L, 2L, 3L);
    }

    // --- where-filter: count ------------------------------------------------------

    @Test
    @DisplayName("count() with where(...) executes a filtered COUNT, binding the where value(s)")
    void countWithWhereExecutesFilteredCount() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 2L));

        long count =
                readChainController(script).where(KekropCondition.field("active").eq(true)).count();

        assertThat(count).isEqualTo(2L);
        assertThat(script.executedSql)
                .containsExactly("SELECT COUNT(*) FROM read_chain_probe WHERE active = ?");
        assertThat(script.lastBinds()).containsExactly(true);
    }

    @Test
    @DisplayName("count() ignores sortedBy(...): the rendered COUNT statement carries no ORDER BY")
    void countIgnoresSortedBy() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 4L));

        long count = readChainController(script).sortedBy("name").count();

        assertThat(count).isEqualTo(4L);
        assertThat(script.executedSql).containsExactly("SELECT COUNT(*) FROM read_chain_probe");
    }

    @Test
    @DisplayName(
            "the unfiltered count() shape (no where() call) is unchanged: no WHERE clause at all")
    void unfilteredCountHasNoWhereClause() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 9L));

        long count = readChainController(script).count();

        assertThat(count).isEqualTo(9L);
        assertThat(script.executedSql).containsExactly("SELECT COUNT(*) FROM read_chain_probe");
    }

    // --- where-filter: validation matrix, fail-fast, never last-wins ----------------

    @Test
    @DisplayName(
            "where(...) on an unknown field fails fast, listing every known field including \"id\"")
    void whereOnUnknownFieldFailsFastListingKnownFields() {
        Script script = new Script();

        assertThatThrownBy(() ->
                        readChainController(script).where(KekropCondition.field("nope").eq("x")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("nope")
                .hasMessageContaining("id")
                .hasMessageContaining("name");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "where(...) with a value/attribute-type mismatch fails fast, never reaching fetch()")
    void whereWithTypeMismatchFailsFast() {
        Script script = new Script();

        assertThatThrownBy(() ->
                        readChainController(script)
                                .where(KekropCondition.field("active").eq("yes")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active")
                .hasMessageContaining("BOOL");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("where(...) with like() on a non-STRING/TEXT attribute (BOOL) fails fast")
    void whereWithLikeOnNonStringAttributeFailsFast() {
        Script script = new Script();

        assertThatThrownBy(() ->
                        readChainController(script)
                                .where(KekropCondition.field("active").like("t%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("where(...) with an ordering comparison on a BOOL attribute fails fast")
    void whereWithOrderingComparisonOnBoolAttributeFailsFast() {
        Script script = new Script();

        assertThatThrownBy(() ->
                        readChainController(script)
                                .where(KekropCondition.field("active").gt(false)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("active")
                .hasMessageContaining("BOOL");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("a second where(...) call on the same chain fails fast, never last-wins")
    void secondWhereCallFailsFast() {
        Script script = new Script();

        KekropQuery<ReadChainProbeEntity> filtered =
                readChainController(script).where(KekropCondition.field("name").eq("alice"));

        assertThatThrownBy(() -> filtered.where(KekropCondition.field("score").eq(1)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("where(...) was already called");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("count() after page(...) fails fast — counting one page is meaningless")
    void countAfterPageFailsFast() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).page(0, 5).count())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("count()")
                .hasMessageContaining("page(...)");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "a rejected second where(...) call does not corrupt the already-filtered chain: the "
                    + "original chain remains usable and its filter is unchanged")
    void rejectedSecondWhereCallLeavesOriginalChainUsable() {
        Script script = new Script();
        script.queryRows.add(Map.of("id", 1L, "name", "alice"));

        KekropQuery<ReadChainProbeEntity> filtered =
                readChainController(script).where(KekropCondition.field("name").eq("alice"));

        assertThatThrownBy(() -> filtered.where(KekropCondition.field("score").eq(1)))
                .isInstanceOf(KekropDatabaseException.class);

        List<ReadChainProbeEntity> rows = filtered.fetch();
        assertThat(rows).extracting(ReadChainProbeEntity::name).containsExactly("alice");
        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe WHERE name = ? ORDER BY id ASC");
    }

    // --- where-filter: adversarial coverage ----------------------

    /**
     * A deliberately hostile {@link Dialect}: renders an {@code And} of exactly two {@code Comparison}
     * operands with its two {@code ?} placeholders in the OPPOSITE order from the resolved predicate's
     * own left-to-right operand order, while still emitting one matching {@link BindSlot.WhereValue}
     * per placeholder, in the same (swapped) order — probing that {@link CrudExecutor} binds strictly by
     * {@link BindSlot.WhereValue#index()} into the flattened where-value list, never by any assumption
     * that placeholder order matches the predicate tree's own left-to-right order (the "slot list IS the
     * bind contract" rule, {@link BindSlot}). Every other {@link WherePredicate} shape is unsupported —
     * this dialect exists only to probe this one adversarial ordering.
     */
    private static final class ReorderingHostileDialect implements Dialect {
        @Override
        public @NotNull String name() {
            return "hostile-reordering-test";
        }

        @Override
        public int supportedServerMajorVersion() {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull DmlStatement insertSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull DmlStatement updateSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate versionPredicate) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull DmlStatement selectByIdSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull DmlStatement countSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull DmlStatement deleteSql(
                @NotNull String physicalTableName, @NotNull TableMeta table) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull DmlStatement upsertSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull String> keyColumns,
                boolean overwrite) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover upsert");
        }

        @Override
        public @NotNull DmlStatement deleteWhereSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover delete by predicate");
        }

        @Override
        public @NotNull DmlStatement lockedBatchSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where,
                int limit) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover batched locking reads");
        }

        @Override
        public @NotNull DmlStatement lockedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull WherePredicate where) {
            throw new UnsupportedOperationException(
                    "not exercised: this dialect does not cover upsert");
        }

        @Override
        public @NotNull List<@NotNull ActualTable> introspect(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull List<@NotNull String> ddl(@NotNull SchemaOperation operation) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull List<@NotNull String> externalIdBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull List<@NotNull String> timestampBackfillDdl(
                @NotNull String physicalTableName, @NotNull AttributeMeta column) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull DmlStatement pagedSelectSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                boolean paged,
                @Nullable WherePredicate where) {
            List<BindSlot> slots = new ArrayList<>();
            StringBuilder sql = new StringBuilder("SELECT * FROM ").append(physicalTableName);
            if (where instanceof WherePredicate.And(List<WherePredicate> operands)
                    && operands.size() == 2
                    && operands.get(0) instanceof WherePredicate.Comparison first
                    && operands.get(1) instanceof WherePredicate.Comparison second) {
                // Deliberately swapped: the SECOND operand's placeholder/slot is emitted FIRST.
                sql.append(" WHERE ")
                        .append(second.column())
                        .append(" = ? AND ")
                        .append(first.column())
                        .append(" = ?");
                slots.add(new BindSlot.WhereValue(second.valueIndex()));
                slots.add(new BindSlot.WhereValue(first.valueIndex()));
            } else if (where != null) {
                throw new UnsupportedOperationException(
                        "ReorderingHostileDialect only supports a 2-operand And of Comparisons.");
            }
            return new DmlStatement(sql.toString(), slots);
        }

        @Override
        public @NotNull DmlStatement pagedSelectWithTotalSql(
                @NotNull String physicalTableName,
                @NotNull TableMeta table,
                @NotNull List<@NotNull SortKey> sortKeys,
                @Nullable WherePredicate where) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public void lockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public void unlockChangeLog(
                @NotNull Connection connection,
                @NotNull String databaseName,
                @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public void ensureChangeLogHistoryTable(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull List<@NotNull AppliedChangeLogEntry> appliedChangeLogEntries(
                @NotNull Connection connection, @NotNull String tableNamePrefix) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public void recordChangeLogApplied(
                @NotNull Connection connection,
                @NotNull String tableNamePrefix,
                @NotNull String id,
                @NotNull String checksum,
                boolean baseline) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull List<@NotNull String> changeLogDdl(@NotNull ChangeLogOperation operation) {
            throw new UnsupportedOperationException("not exercised");
        }
    }

    @Test
    @DisplayName(
            "CrudExecutor binds WHERE values strictly by BindSlot.WhereValue index, not by textual "
                    + "placeholder order — a hostile dialect that renders the two operands' placeholders in "
                    + "reverse order still binds the correct value to each")
    void executorBindsWhereValuesByIndexEvenWhenDialectReordersThePlaceholders() {
        Script script = new Script();
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        CrudExecutor executor =
                new CrudExecutor(new ReorderingHostileDialect(), transactionContext, "");
        TableController<ReadChainProbeEntity> controller =
                new TableController<>(ReadChainProbeEntity.class, executor);

        controller
                .where(
                        KekropCondition.and(
                                KekropCondition.field("name").eq("alice"),
                                KekropCondition.field("score").eq(7)))
                .fetch();

        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe WHERE score = ? AND name = ?");
        // The SQL text asks for score first, then name — and the bound values follow that same
        // (reordered) sequence exactly, proving the executor honors BindSlot.WhereValue's own index
        // rather than assuming placeholder order matches the predicate tree's left-to-right order.
        assertThat(script.lastBinds()).containsExactly(7, "alice");
    }

    @Test
    @DisplayName(
            "where(...) composes with BOTH sortedBy(...) and page(...), in every one of the six "
                    + "call orders, rendering the identical final statement each time")
    void whereComposesWithSortedByAndPageInEveryCallOrder() {
        String expectedSql =
                "SELECT * FROM read_chain_probe WHERE score > ? ORDER BY name ASC, id ASC LIMIT ? OFFSET ?";

        Script whereSortedByPage = new Script();
        readChainController(whereSortedByPage)
                .where(KekropCondition.field("score").gt(10))
                .sortedBy("name")
                .page(0, 5)
                .fetch();
        assertThat(whereSortedByPage.executedSql).containsExactly(expectedSql);

        Script wherePageSortedBy = new Script();
        readChainController(wherePageSortedBy)
                .where(KekropCondition.field("score").gt(10))
                .page(0, 5)
                .sortedBy("name")
                .fetch();
        assertThat(wherePageSortedBy.executedSql).containsExactly(expectedSql);

        Script sortedByWherePage = new Script();
        readChainController(sortedByWherePage)
                .sortedBy("name")
                .where(KekropCondition.field("score").gt(10))
                .page(0, 5)
                .fetch();
        assertThat(sortedByWherePage.executedSql).containsExactly(expectedSql);

        Script sortedByPageWhere = new Script();
        readChainController(sortedByPageWhere)
                .sortedBy("name")
                .page(0, 5)
                .where(KekropCondition.field("score").gt(10))
                .fetch();
        assertThat(sortedByPageWhere.executedSql).containsExactly(expectedSql);

        Script pageWhereSortedBy = new Script();
        readChainController(pageWhereSortedBy)
                .page(0, 5)
                .where(KekropCondition.field("score").gt(10))
                .sortedBy("name")
                .fetch();
        assertThat(pageWhereSortedBy.executedSql).containsExactly(expectedSql);

        Script pageSortedByWhere = new Script();
        readChainController(pageSortedByWhere)
                .page(0, 5)
                .sortedBy("name")
                .where(KekropCondition.field("score").gt(10))
                .fetch();
        assertThat(pageSortedByWhere.executedSql).containsExactly(expectedSql);
    }

    @Test
    @DisplayName(
            "count() with where(...) AND a prior sortedBy(...) still ignores the sort but applies "
                    + "the filter — the two rules (count ignores sort, count honors where) compose")
    void countWithWhereAndSortedByIgnoresSortButAppliesFilter() {
        Script script = new Script();
        script.queryRows.add(Map.of("count", 1L));

        long count =
                readChainController(script)
                        .sortedBy("name")
                        .where(KekropCondition.field("active").eq(true))
                        .count();

        assertThat(count).isEqualTo(1L);
        assertThat(script.executedSql)
                .containsExactly("SELECT COUNT(*) FROM read_chain_probe WHERE active = ?");
    }

    @Test
    @DisplayName(
            "sortedBy(\"id\") and where(field(\"id\")...) compose on the same special key without "
                    + "conflict: the WHERE clause and the ORDER BY both address the surrogate id column")
    void whereAndSortedByOnTheSameIdFieldComposeWithoutConflict() {
        Script script = new Script();

        readChainController(script)
                .sortedBy("id")
                .where(KekropCondition.field("id").gt(5L))
                .fetch();

        assertThat(script.executedSql)
                .containsExactly("SELECT * FROM read_chain_probe WHERE id > ? ORDER BY id ASC");
        assertThat(script.lastBinds()).containsExactly(5L);
    }

    // ---  fetchPage paged-with-total terminal --------------------------------

    @Test
    @DisplayName(
            "fetchPage(page, size) returns the page's rows AND the window total from ONE statement")
    void fetchPageReturnsRowsAndTotalFromOneStatement() {
        Script script = new Script();
        script.queryRows.add(
                Map.of("id", 1L, "name", "alice", Dialect.COUNT_TOTAL_COLUMN_ALIAS, 5L));
        script.queryRows.add(Map.of("id", 2L, "name", "bob", Dialect.COUNT_TOTAL_COLUMN_ALIAS, 5L));

        KekropPage<ReadChainProbeEntity> page = readChainController(script).fetchPage(0, 2);

        assertThat(page.items())
                .extracting(ReadChainProbeEntity::id, ReadChainProbeEntity::name)
                .containsExactly(tuple(1L, "alice"), tuple(2L, "bob"));
        assertThat(page.countTotal()).isEqualTo(5L);
        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT *, COUNT(*) OVER() AS kekrop_count_total FROM read_chain_probe ORDER BY id ASC "
                                + "LIMIT ? OFFSET ?");
        assertThat(script.lastBinds()).containsExactly(2L, 0L);
    }

    @Test
    @DisplayName(
            "fetchPage(...) past the end of the matching rows falls back to a separate count() "
                    + "query — the windowed statement's own total is never observed when it returns zero rows")
    void fetchPagePastTheEndFallsBackToSeparateCount() {
        Script script = new Script();
        script.queryRowsSequence.add(List.of());
        script.queryRowsSequence.add(List.of(Map.of("count", 5L)));

        KekropPage<ReadChainProbeEntity> page = readChainController(script).fetchPage(50, 20);

        assertThat(page.items()).isEmpty();
        assertThat(page.countTotal()).isEqualTo(5L);
        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT *, COUNT(*) OVER() AS kekrop_count_total FROM read_chain_probe ORDER BY id ASC "
                                + "LIMIT ? OFFSET ?",
                        "SELECT COUNT(*) FROM read_chain_probe");
    }

    @Test
    @DisplayName(
            "fetchPage(...) on an entirely empty table falls back the same way, returning an empty "
                    + "page with countTotal 0")
    void fetchPageOnEmptyTableReturnsEmptyPageWithZeroTotal() {
        Script script = new Script();
        script.queryRowsSequence.add(List.of());
        script.queryRowsSequence.add(List.of(Map.of("count", 0L)));

        KekropPage<ReadChainProbeEntity> page = readChainController(script).fetchPage(0, 20);

        assertThat(page.items()).isEmpty();
        assertThat(page.countTotal()).isZero();
    }

    @Test
    @DisplayName(
            "fetchPage(...) fails fast when combined with an earlier page(...) call on the chain")
    void fetchPageAfterPageCallFailsFast() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).page(0, 2).fetchPage(0, 2))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("fetchPage");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "fetchPage(page, size) rejects page < 0, mirroring page(page, size)'s own validation")
    void fetchPageRejectsNegativePage() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).fetchPage(-1, 5))
                .isInstanceOf(KekropPagingException.class)
                .hasMessageContaining("-1");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "fetchPage(page, size) rejects size < 1, mirroring page(page, size)'s own validation")
    void fetchPageRejectsSizeBelowOne() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).fetchPage(0, 0))
                .isInstanceOf(KekropPagingException.class)
                .hasMessageContaining("0");
        assertThat(script.executedSql).isEmpty();
    }

    // --- DATABASE-QUERY-8: chain state is checked before the arguments
    // ---------------------------------

    @Test
    @DisplayName(
            "on an already-paged chain a bad page or size reports the chain-state exception, not the "
                    + "paging one, for page(...) and for fetchPage(...)")
    void chainStateIsCheckedBeforeTheArgumentsOnPageAndFetchPage() {
        Script script = new Script();

        assertThatThrownBy(() -> readChainController(script).page(0, 5).page(-1, 0))
                .isInstanceOf(KekropDatabaseException.class)
                .isNotInstanceOf(KekropPagingException.class)
                .hasMessageContaining("page(...) was already called");
        assertThatThrownBy(() -> readChainController(script).page(0, 5).fetchPage(-1, 0))
                .isInstanceOf(KekropDatabaseException.class)
                .isNotInstanceOf(KekropPagingException.class)
                .hasMessageContaining("cannot be combined with an earlier page(...) call");
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "fetchPage(...) past the end throws KekropDatabaseException when the fallback count "
                    + "statement returns no row")
    void fetchPageFallbackCountReturningNoRowFailsFast() {
        Script script = new Script();
        script.queryRowsSequence.add(List.of());
        script.queryRowsSequence.add(List.of());

        assertThatThrownBy(() -> readChainController(script).fetchPage(50, 20))
                .isInstanceOf(KekropDatabaseException.class);
    }
}

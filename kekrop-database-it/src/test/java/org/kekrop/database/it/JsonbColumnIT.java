package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.database.it.SchemaIntrospectionColumnsIT.onlyTable;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.crud.TableController;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.JdbcValues;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.core.schema.SchemaReconciler;
import org.kekrop.database.postgres.PostgresDialect;

// Pins DATABASE-TYPE-15, DATABASE-TYPE-16, DATABASE-TYPE-17, DATABASE-CORE-RECONCILE-23,
// DATABASE-CORE-CRUD-19, DATABASE-CORE-WHERE-16, DATABASE-QUERY-25, DATABASE-POSTGRES-TYPES-1,
// DATABASE-POSTGRES-INTROSPECT-6, DATABASE-POSTGRES-WHERE-9.
/**
 * Live-database coverage of {@link ColumnType#JSONB} against real PostgreSQL: reconciliation creates a
 * {@code jsonb} column and converges, a document round-trips JSON-equal through the ordinary save/load
 * path, {@code eq} compares by jsonb equality (semantic, not textual), invalid JSON surfaces as a
 * {@link KekropDatabaseException} naming the table and the column, and the operators and the sort that
 * have no meaning on a JSON document are refused before any connection is borrowed.
 *
 * <p>The entity and its {@link EntityAccess} are hand-written nested types standing in for handler
 * output, the idiom {@link ColumnTypeWriteRoundTripIT} uses.
 */
@ExtendWith(PostgresItExtension.class)
class JsonbColumnIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String PHYSICAL_TABLE = "jsonb_probe";

    private static final TableMeta TABLE =
            new TableMeta(
                    PHYSICAL_TABLE,
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 50, -1, -1, false, null),
                            new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null)),
                    List.of());

    private static final String DOCUMENT = "{\"a\": 1, \"b\": [1, 2]}";
    // The same JSON value as DOCUMENT with different whitespace and key order.
    private static final String DOCUMENT_REORDERED = "{ \"b\":[1,2],\n   \"a\" :1 }";

    private static final AtomicInteger CONNECTIONS_BORROWED = new AtomicInteger();

    private static TableController<ProbeEntity> controller;
    private static CrudExecutor executor;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        EntityRegistry.register(ProbeEntity.class, TABLE);
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeAccess());
        EntityRegistry.registerFieldNames(
                ProbeEntity.class, Map.of("label", "label", "doc", "doc"));
        executor = new CrudExecutor(DIALECT, new TransactionContext(new CountingDataSource()), "");
        controller = new TableController<>(ProbeEntity.class, executor);
    }

    // ---- reconciliation ----

    @Test
    void reconcileCreatesAJsonbColumnAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "jsonb-column-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        SchemaReconciler.reconcile(DIALECT, connection, config);
        String typeAfterFirstRun = physicalType(connection);
        short attnumAfterFirstRun = attnum(connection);
        executor.save(probe("kept", DOCUMENT));
        SchemaReconciler.reconcile(DIALECT, connection, config);

        assertThat(typeAfterFirstRun).isEqualTo("jsonb");
        assertThat(attnum(connection))
                .as("a no-op second run must not drop and re-add the column")
                .isEqualTo(attnumAfterFirstRun);
        assertThat(controller.fetch()).extracting(ProbeEntity::label).containsExactly("kept");
        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), PHYSICAL_TABLE);
        assertThat(table.unmappableColumns()).isEmpty();
        assertThat(table.meta().attributes())
                .contains(new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null));
    }

    // ---- save / load ----

    @Test
    void savedDocumentLoadsBackAsTheSameJsonValue(Connection connection) throws SQLException {
        createTable(connection);
        ProbeEntity saved = probe("round-trip", DOCUMENT_REORDERED);

        executor.save(saved);
        ProbeEntity loaded =
                executor.get(ProbeEntity.class, Objects.requireNonNull(saved.id())).orElseThrow();

        assertThat(sameJson(connection, DOCUMENT, Objects.requireNonNull(loaded.doc))).isTrue();
    }

    @Test
    void javaNullIsSqlNullAndTheJsonLiteralNullIsAnOrdinaryValue(Connection connection)
            throws SQLException {
        createTable(connection);
        ProbeEntity absent = probe("absent", null);
        ProbeEntity literal = probe("literal", "null");

        executor.save(absent);
        executor.save(literal);
        ProbeEntity loadedAbsent =
                executor.get(ProbeEntity.class, Objects.requireNonNull(absent.id())).orElseThrow();
        ProbeEntity loadedLiteral =
                executor.get(ProbeEntity.class, Objects.requireNonNull(literal.id())).orElseThrow();

        assertThat(loadedAbsent.doc).isNull();
        assertThat(loadedLiteral.doc).isEqualTo("null");
        assertThat(controller.where(KekropCondition.field("doc").isNull()).fetch())
                .extracting(ProbeEntity::label)
                .containsExactly("absent");
        assertThat(controller.where(KekropCondition.field("doc").isNotNull()).fetch())
                .extracting(ProbeEntity::label)
                .containsExactly("literal");
    }

    @Test
    void savingTextThatIsNotJsonFailsWithAKekropExceptionNamingTheTableAndTheColumn(
            Connection connection) throws SQLException {
        createTable(connection);

        assertThatThrownBy(() -> executor.save(probe("bad", "not json")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PHYSICAL_TABLE)
                .hasMessageContaining("doc");
    }

    @Test
    void updatingToTextThatIsNotJsonFailsWithAKekropExceptionNamingTheTableAndTheColumn(
            Connection connection) throws SQLException {
        createTable(connection);
        ProbeEntity entity = probe("upd", DOCUMENT);
        executor.save(entity);
        entity.doc = "not json";

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PHYSICAL_TABLE)
                .hasMessageContaining("doc");
    }

    // ---- conditions ----

    @Test
    void eqMatchesASemanticallyEqualDocumentWithDifferentWhitespaceAndKeyOrder(
            Connection connection) throws SQLException {
        createTable(connection);
        executor.save(probe("match", DOCUMENT));
        executor.save(probe("other", "{\"a\": 2}"));

        List<ProbeEntity> found =
                controller.where(KekropCondition.field("doc").eq(DOCUMENT_REORDERED)).fetch();

        assertThat(found).extracting(ProbeEntity::label).containsExactly("match");
    }

    @Test
    void notEqExcludesTheSemanticallyEqualDocument(Connection connection) throws SQLException {
        createTable(connection);
        executor.save(probe("match", DOCUMENT));
        executor.save(probe("other", "{\"a\": 2}"));

        List<ProbeEntity> found =
                controller.where(KekropCondition.field("doc").notEq(DOCUMENT_REORDERED)).fetch();

        assertThat(found).extracting(ProbeEntity::label).containsExactly("other");
    }

    @Test
    void inMatchesEveryListedDocumentBySemanticEquality(Connection connection) throws SQLException {
        createTable(connection);
        executor.save(probe("one", DOCUMENT));
        executor.save(probe("two", "[]"));
        executor.save(probe("three", "{\"c\": 3}"));

        List<ProbeEntity> found =
                controller
                        .where(KekropCondition.field("doc").in(DOCUMENT_REORDERED, "[ ]"))
                        .fetch();
        long count =
                controller
                        .where(KekropCondition.field("doc").in(DOCUMENT_REORDERED, "[ ]"))
                        .count();

        assertThat(found).extracting(ProbeEntity::label).containsExactlyInAnyOrder("one", "two");
        assertThat(count).isEqualTo(2);
    }

    @Test
    void aConditionValueThatIsNotJsonFailsWithAKekropExceptionNamingTheTableAndTheColumn(
            Connection connection) throws SQLException {
        createTable(connection);
        executor.save(probe("row", DOCUMENT));

        assertThatThrownBy(
                        () -> controller.where(KekropCondition.field("doc").eq("not json")).fetch())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PHYSICAL_TABLE)
                .hasMessageContaining("doc");
    }

    // ---- refusals, before any SQL ----

    @Test
    void orderingComparisonsAreRefusedAtWhereBeforeAnyConnectionIsBorrowed() {
        int before = CONNECTIONS_BORROWED.get();

        assertThatThrownBy(() -> controller.where(KekropCondition.field("doc").lt(DOCUMENT)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc");
        assertThatThrownBy(() -> controller.where(KekropCondition.field("doc").lte(DOCUMENT)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc");
        assertThatThrownBy(() -> controller.where(KekropCondition.field("doc").gt(DOCUMENT)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc");
        assertThatThrownBy(() -> controller.where(KekropCondition.field("doc").gte(DOCUMENT)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc");

        assertThat(CONNECTIONS_BORROWED.get())
                .as("no SQL may run for a refused condition")
                .isEqualTo(before);
    }

    @Test
    void likeIsRefusedAtWhereBeforeAnyConnectionIsBorrowed() {
        int before = CONNECTIONS_BORROWED.get();

        assertThatThrownBy(() -> controller.where(KekropCondition.field("doc").like("%a%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc")
                .hasMessageContaining("like");

        assertThat(CONNECTIONS_BORROWED.get())
                .as("no SQL may run for a refused condition")
                .isEqualTo(before);
    }

    @Test
    void sortedByIsRefusedAtTheSortedByCallBeforeAnyConnectionIsBorrowed() {
        int before = CONNECTIONS_BORROWED.get();

        assertThatThrownBy(() -> controller.sortedBy("doc"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("doc");

        assertThat(CONNECTIONS_BORROWED.get())
                .as("no SQL may run for a refused sort")
                .isEqualTo(before);
    }

    // ---- helpers ----

    private static void createTable(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(TABLE))) {
                statement.execute(ddl);
            }
        }
    }

    private static @NotNull ProbeEntity probe(@NotNull String label, @Nullable String doc) {
        ProbeEntity entity = new ProbeEntity();
        entity.label = label;
        entity.doc = doc;
        return entity;
    }

    private static @NotNull String physicalType(@NotNull Connection connection)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT format_type(atttypid, atttypmod) FROM pg_attribute "
                                + "WHERE attrelid = ?::regclass AND attname = 'doc'")) {
            statement.setString(1, PHYSICAL_TABLE);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).as("column doc must exist").isTrue();
                return rs.getString(1);
            }
        }
    }

    private static short attnum(@NotNull Connection connection) throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT attnum FROM pg_attribute WHERE attrelid = ?::regclass AND attname = 'doc'")) {
            statement.setString(1, PHYSICAL_TABLE);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).as("column doc must exist").isTrue();
                return rs.getShort(1);
            }
        }
    }

    /** JSON value equality as PostgreSQL itself defines it, so the test needs no JSON library. */
    private static boolean sameJson(
            @NotNull Connection connection, @NotNull String left, @NotNull String right)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT ?::jsonb = ?::jsonb")) {
            statement.setString(1, left);
            statement.setString(2, right);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }

    /** Counts every borrowed connection, so a refusal that happens "before any SQL" is observable. */
    private static final class CountingDataSource implements DataSource {
        private final ItDataSource delegate = new ItDataSource();

        @Override
        public @NotNull Connection getConnection() throws SQLException {
            CONNECTIONS_BORROWED.incrementAndGet();
            return delegate.getConnection();
        }

        @Override
        public @NotNull Connection getConnection(String username, String password)
                throws SQLException {
            return getConnection();
        }

        @Override
        public PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(PrintWriter out) {
            // Not needed by this fixture.
        }

        @Override
        public void setLoginTimeout(int seconds) {
            // Not needed by this fixture.
        }

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            throw new SQLFeatureNotSupportedException(
                    "CountingDataSource does not support java.util.logging");
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            throw new SQLException("CountingDataSource wraps nothing: " + iface);
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return false;
        }
    }

    static final class ProbeEntity implements KekropEntity {
        private @Nullable Long id;
        @Nullable String label;
        @Nullable String doc;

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
                case "doc" -> entity.doc;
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
            entity.doc = JdbcValues.string(row, "doc");
            return entity;
        }
    }
}

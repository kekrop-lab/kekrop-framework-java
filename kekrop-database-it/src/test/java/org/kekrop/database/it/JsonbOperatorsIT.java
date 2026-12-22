package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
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
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.crud.TableController;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.JdbcValues;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

// Pins DATABASE-CONDITION-3, DATABASE-CONDITION-5, DATABASE-CONDITION-12, DATABASE-CONDITION-13,
// DATABASE-CONDITION-14, DATABASE-QUERY-12, DATABASE-QUERY-17, DATABASE-CORE-WHERE-1,
// DATABASE-CORE-WHERE-16, DATABASE-CORE-WHERE-17, DATABASE-CORE-WHERE-18, DATABASE-CORE-WHERE-19,
// DATABASE-CORE-WHERE-20, DATABASE-POSTGRES-WHERE-4, DATABASE-POSTGRES-WHERE-13,
// DATABASE-POSTGRES-WHERE-14, DATABASE-POSTGRES-WHERE-16.
/**
 * Live-database coverage of the JSONB condition operators against real PostgreSQL: containment in both
 * directions (including a document nested inside an array element), the three key-existence operators
 * (which prove the doubled-question-mark JDBC escape end to end), the text accessor at a path with the
 * string operator set (including an array index element and a missing path), and the refusals: every
 * new operator on a {@code STRING} attribute before any connection is borrowed, and invalid JSON in
 * {@code contains}/{@code containedBy} as a {@link KekropDatabaseException} naming the column.
 *
 * <p>The entity and its {@link EntityAccess} are hand-written nested types standing in for handler
 * output, the idiom {@link JsonbColumnIT} uses.
 */
@ExtendWith(PostgresItExtension.class)
class JsonbOperatorsIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String PHYSICAL_TABLE = "jsonb_ops_probe";

    private static final TableMeta TABLE =
            new TableMeta(
                    PHYSICAL_TABLE,
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 50, -1, -1, false, null),
                            new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null)),
                    List.of());

    private static final AtomicInteger CONNECTIONS_BORROWED = new AtomicInteger();

    private static TableController<DocEntity> controller;
    private static CrudExecutor executor;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        EntityRegistry.register(DocEntity.class, TABLE);
        EntityRegistry.registerAccess(DocEntity.class, new DocAccess());
        EntityRegistry.registerFieldNames(DocEntity.class, Map.of("label", "label", "doc", "doc"));
        executor = new CrudExecutor(DIALECT, new TransactionContext(new CountingDataSource()), "");
        controller = new TableController<>(DocEntity.class, executor);
    }

    // ---- contains / containedBy ----

    @Test
    void containsMatchesTheRowsWhoseDocumentHoldsThePairAtTheTopLevelOnly(Connection connection)
            throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller.where(KekropCondition.field("doc").contains("{\"cardId\": 5}")).fetch();

        // "nested" holds the pair inside an array element, which a top-level containment does not
        // see.
        assertThat(found).extracting(DocEntity::label).containsExactly("card5");
    }

    @Test
    void containsMatchesADocumentNestedInsideAnArrayElement(Connection connection)
            throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller
                        .where(
                                KekropCondition.field("doc")
                                        .contains("{\"deck\": [{\"cardId\": 5}]}"))
                        .fetch();

        assertThat(found).extracting(DocEntity::label).containsExactly("nested");
    }

    @Test
    void containsFetchAndCountAgreeAndAPairNoRowHoldsMatchesNothing(Connection connection)
            throws SQLException {
        seed(connection);
        KekropCondition absent = KekropCondition.field("doc").contains("{\"cardId\": 99}");
        KekropCondition present = KekropCondition.field("doc").contains("{\"cardId\": 6}");

        assertThat(controller.where(absent).fetch()).isEmpty();
        assertThat(controller.where(absent).count()).isZero();
        assertThat(controller.where(present).count()).isEqualTo(1);
    }

    @Test
    void containedByMatchesTheRowsWhoseDocumentIsHeldByTheArgument(Connection connection)
            throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller
                        .where(
                                KekropCondition.field("doc")
                                        .containedBy(
                                                "{\"cardId\": 5, \"name\": \"Fireball\", \"extra\": true}"))
                        .fetch();

        // The empty object is contained by every object; a NULL document matches nothing.
        assertThat(found).extracting(DocEntity::label).containsExactlyInAnyOrder("card5", "empty");
    }

    // ---- hasKey / hasAnyKey / hasAllKeys: the "??" escape through PgJDBC ----

    @Test
    void hasKeyMatchesATopLevelKeyOnly(Connection connection) throws SQLException {
        seed(connection);

        List<DocEntity> topLevel =
                controller.where(KekropCondition.field("doc").hasKey("cardId")).fetch();
        List<DocEntity> nestedOnly =
                controller.where(KekropCondition.field("doc").hasKey("str")).fetch();

        assertThat(topLevel)
                .extracting(DocEntity::label)
                .containsExactlyInAnyOrder("card5", "card6");
        assertThat(nestedOnly).as("a key inside a nested object does not match").isEmpty();
    }

    @Test
    void hasKeyMatchesATopLevelArrayStringElement(Connection connection) throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller.where(KekropCondition.field("doc").hasKey("alpha")).fetch();

        assertThat(found).extracting(DocEntity::label).containsExactly("arr");
    }

    @Test
    void hasKeyFollowedByAnOrdinaryPlaceholderKeepsTheBindOrderSoTheEscapeIsNotAPlaceholder(
            Connection connection) throws SQLException {
        seed(connection);
        KekropCondition both =
                KekropCondition.and(
                        KekropCondition.field("doc").hasKey("cardId"),
                        KekropCondition.field("label").eq("card6"));

        List<DocEntity> found = controller.where(both).fetch();
        long count = controller.where(both).count();

        assertThat(found).extracting(DocEntity::label).containsExactly("card6");
        assertThat(count).isEqualTo(1);
    }

    @Test
    void hasAnyKeyMatchesWhenAtLeastOneListedKeyIsPresent(Connection connection)
            throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller
                        .where(KekropCondition.field("doc").hasAnyKey("nope", "cardId", "deck"))
                        .fetch();
        List<DocEntity> arrayElement =
                controller.where(KekropCondition.field("doc").hasAnyKey("nope", "beta")).fetch();

        assertThat(found)
                .extracting(DocEntity::label)
                .containsExactlyInAnyOrder("card5", "card6", "nested");
        assertThat(arrayElement).extracting(DocEntity::label).containsExactly("arr");
    }

    @Test
    void hasAllKeysMatchesOnlyWhenEveryListedKeyIsPresent(Connection connection)
            throws SQLException {
        seed(connection);

        List<DocEntity> both =
                controller.where(KekropCondition.field("doc").hasAllKeys("cardId", "name")).fetch();
        List<DocEntity> mixed =
                controller.where(KekropCondition.field("doc").hasAllKeys("cardId", "deck")).fetch();
        List<DocEntity> arrayElements =
                controller.where(KekropCondition.field("doc").hasAllKeys("alpha", "beta")).fetch();

        assertThat(both).extracting(DocEntity::label).containsExactly("card5");
        assertThat(mixed).isEmpty();
        assertThat(arrayElements).extracting(DocEntity::label).containsExactly("arr");
    }

    @Test
    void keyOperatorsComposeWithNotAndPathWithoutShiftingBinds(Connection connection)
            throws SQLException {
        seed(connection);
        KekropCondition condition =
                KekropCondition.and(
                        KekropCondition.field("doc").hasAnyKey("cardId", "deck"),
                        KekropCondition.not(KekropCondition.field("doc").hasKey("deck")),
                        KekropCondition.field("doc").path("cardId").eq("6"));

        List<DocEntity> found = controller.where(condition).fetch();

        assertThat(found).extracting(DocEntity::label).containsExactly("card6");
    }

    // ---- path(...) ----

    @Test
    void pathEqComparesTheTextAtANestedObjectPath(Connection connection) throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller
                        .where(KekropCondition.field("doc").path("stats", "str").eq("18"))
                        .fetch();

        assertThat(found).extracting(DocEntity::label).containsExactly("sheet");
    }

    @Test
    void pathReadsANumberAsItsLiteralText(Connection connection) throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller
                        .where(KekropCondition.field("doc").path("stats", "dex").eq("12"))
                        .fetch();

        assertThat(found).extracting(DocEntity::label).containsExactly("sheet");
    }

    @Test
    void pathLikeOnAnArrayIndexPathSelectsTheMatchingElement(Connection connection)
            throws SQLException {
        seed(connection);

        List<DocEntity> first =
                controller
                        .where(KekropCondition.field("doc").path("items", "0", "name").like("Sw%"))
                        .fetch();
        List<DocEntity> second =
                controller
                        .where(KekropCondition.field("doc").path("items", "1", "name").like("Sw%"))
                        .fetch();

        assertThat(first).extracting(DocEntity::label).containsExactly("sheet");
        assertThat(second).isEmpty();
    }

    @Test
    void pathEqOnAnArrayIndexPathSelectsTheMatchingElement(Connection connection)
            throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller
                        .where(KekropCondition.field("doc").path("items", "1", "name").eq("Axe"))
                        .fetch();

        assertThat(found).extracting(DocEntity::label).containsExactly("sheet");
    }

    @Test
    void aMissingPathMatchesIsNullAndAPresentPathMatchesIsNotNull(Connection connection)
            throws SQLException {
        seed(connection);

        List<DocEntity> missing =
                controller.where(KekropCondition.field("doc").path("cardId").isNull()).fetch();
        List<DocEntity> present =
                controller.where(KekropCondition.field("doc").path("cardId").isNotNull()).fetch();

        assertThat(missing)
                .extracting(DocEntity::label)
                .as(
                        "a missing path, an array document, an empty object and a SQL NULL document are all NULL")
                .containsExactlyInAnyOrder("nested", "sheet", "empty", "arr", "absent");
        assertThat(present)
                .extracting(DocEntity::label)
                .containsExactlyInAnyOrder("card5", "card6");
    }

    @Test
    void pathNotEqExcludesAMissingPath(Connection connection) throws SQLException {
        seed(connection);

        List<DocEntity> found =
                controller.where(KekropCondition.field("doc").path("cardId").notEq("5")).fetch();

        assertThat(found).extracting(DocEntity::label).containsExactly("card6");
    }

    @Test
    void pathOrderingComparisonsCompareText(Connection connection) throws SQLException {
        seed(connection);
        KekropCondition.PathField cardId = KekropCondition.field("doc").path("cardId");

        assertThat(controller.where(cardId.gt("5")).fetch())
                .extracting(DocEntity::label)
                .containsExactly("card6");
        assertThat(controller.where(cardId.gte("5")).fetch())
                .extracting(DocEntity::label)
                .containsExactlyInAnyOrder("card5", "card6");
        assertThat(controller.where(cardId.lt("6")).fetch())
                .extracting(DocEntity::label)
                .containsExactly("card5");
        assertThat(controller.where(cardId.lte("6")).fetch())
                .extracting(DocEntity::label)
                .containsExactlyInAnyOrder("card5", "card6");
    }

    @Test
    void pathInMatchesAnyListedTextAndAnEmptyListMatchesNothing(Connection connection)
            throws SQLException {
        seed(connection);
        KekropCondition.PathField cardId = KekropCondition.field("doc").path("cardId");

        List<DocEntity> listed = controller.where(cardId.in("5", "99")).fetch();
        List<DocEntity> none = controller.where(cardId.in(List.of())).fetch();
        long listedCount = controller.where(cardId.in("5", "6")).count();

        assertThat(listed).extracting(DocEntity::label).containsExactly("card5");
        assertThat(none).isEmpty();
        assertThat(listedCount).isEqualTo(2);
    }

    // ---- refusals ----

    @Test
    void everyJsonbOperatorOnAStringAttributeIsRefusedAtWhereBeforeAnyConnectionIsBorrowed() {
        int before = CONNECTIONS_BORROWED.get();
        KekropCondition.Field label = KekropCondition.field("label");

        assertThatThrownBy(() -> controller.where(label.contains("{}")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("label");
        assertThatThrownBy(() -> controller.where(label.containedBy("{}")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("label");
        assertThatThrownBy(() -> controller.where(label.hasKey("a")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("label");
        assertThatThrownBy(() -> controller.where(label.hasAnyKey("a", "b")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("label");
        assertThatThrownBy(() -> controller.where(label.hasAllKeys("a", "b")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("label");
        assertThatThrownBy(() -> controller.where(label.path("a").eq("x")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("label");
        assertThatThrownBy(() -> controller.where(label.path("a").isNull()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("label");

        assertThat(CONNECTIONS_BORROWED.get())
                .as("no SQL may run for a refused condition")
                .isEqualTo(before);
    }

    @Test
    void aJsonbOperatorNestedInsideAndNotIsStillRefusedOnAStringAttribute() {
        int before = CONNECTIONS_BORROWED.get();
        KekropCondition nested =
                KekropCondition.and(
                        KekropCondition.field("doc").hasKey("a"),
                        KekropCondition.not(KekropCondition.field("label").hasKey("a")));

        assertThatThrownBy(() -> controller.where(nested))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("label");

        assertThat(CONNECTIONS_BORROWED.get()).isEqualTo(before);
    }

    @Test
    void containsWithTextThatIsNotJsonFailsWithAKekropExceptionNamingTheTableAndTheColumn(
            Connection connection) throws SQLException {
        seed(connection);
        KekropCondition invalid = KekropCondition.field("doc").contains("not json");

        assertThatThrownBy(() -> controller.where(invalid).fetch())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PHYSICAL_TABLE)
                .hasMessageContaining("doc");
        assertThatThrownBy(() -> controller.where(invalid).count())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PHYSICAL_TABLE)
                .hasMessageContaining("doc");
    }

    @Test
    void containedByWithTextThatIsNotJsonFailsWithAKekropExceptionNamingTheTableAndTheColumn(
            Connection connection) throws SQLException {
        seed(connection);
        KekropCondition invalid = KekropCondition.field("doc").containedBy("{not json");

        assertThatThrownBy(() -> controller.where(invalid).fetch())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PHYSICAL_TABLE)
                .hasMessageContaining("doc");
    }

    // ---- helpers ----

    /** Creates the table and saves one document per scenario row; the labels are the row names. */
    private static void seed(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(TABLE))) {
                statement.execute(ddl);
            }
        }
        executor.save(row("card5", "{\"cardId\": 5, \"name\": \"Fireball\"}"));
        executor.save(row("card6", "{\"cardId\": 6}"));
        executor.save(row("nested", "{\"deck\": [{\"cardId\": 5}, {\"cardId\": 7}]}"));
        executor.save(
                row(
                        "sheet",
                        "{\"stats\": {\"str\": \"18\", \"dex\": 12}, "
                                + "\"items\": [{\"name\": \"Sword\"}, {\"name\": \"Axe\"}]}"));
        executor.save(row("empty", "{}"));
        executor.save(row("arr", "[\"alpha\", \"beta\"]"));
        executor.save(row("absent", null));
    }

    private static @NotNull DocEntity row(@NotNull String label, @Nullable String doc) {
        DocEntity entity = new DocEntity();
        entity.label = label;
        entity.doc = doc;
        return entity;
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

    static final class DocEntity implements KekropEntity {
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

    private static final class DocAccess implements EntityAccess<DocEntity> {

        @Override
        public @Nullable Object attributeValue(
                @NotNull DocEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "label" -> entity.label;
                case "doc" -> entity.doc;
                default ->
                        throw new IllegalStateException(
                                "no mapping for attribute '" + attributeName + "'");
            };
        }

        @Override
        public void writeId(@NotNull DocEntity entity, long id) {
            entity.id = id;
        }

        @Override
        public @Nullable Long versionValue(@NotNull DocEntity entity) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public void writeVersion(@NotNull DocEntity entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: this table has no version column");
        }

        @Override
        public @NotNull DocEntity fromRow(@NotNull ResultSet row) throws SQLException {
            DocEntity entity = new DocEntity();
            entity.id = row.getLong("id");
            entity.label = JdbcValues.string(row, "label");
            entity.doc = JdbcValues.string(row, "doc");
            return entity;
        }
    }
}

package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropConstraintViolationException;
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

// Pins DATABASE-TYPE-19, DATABASE-TYPE-18, DATABASE-POSTGRES-TYPES-1, DATABASE-CORE-VALUES-1,
// DATABASE-CORE-CRUD-10, DATABASE-CORE-CRUD-8, DATABASE-HANDLER-HYDRATION-3,
// DATABASE-CORE-WHERE-21,
// DATABASE-CORE-WHERE-3, DATABASE-CORE-WHERE-4, DATABASE-POSTGRES-WHERE-9.
/**
 * Live-database coverage of {@link ColumnType#UUID} against real PostgreSQL: the physical column is the
 * native {@code uuid}, a {@link UUID} round-trips equal through the ordinary save/load path, a Java
 * {@code null} is SQL {@code NULL} and reads back {@code null}, a {@code notNull} attribute rejects
 * {@code null} as every other type does, and the query conditions {@code eq}, {@code notEq}, {@code in},
 * {@code isNull} and the ordering comparisons match exactly the right rows by {@link UUID} value, with a
 * text value and the text-only operators refused.
 *
 * <p>The entity and its {@link EntityAccess} are hand-written nested types standing in for handler
 * output, the idiom {@link JsonbColumnIT} uses. Reconciliation of the column and of an index over it is
 * covered by {@code UuidColumnReconciliationIT}.
 */
@ExtendWith(PostgresItExtension.class)
class UuidColumnIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String PHYSICAL_TABLE = "uuid_probe";

    private static final TableMeta TABLE =
            new TableMeta(
                    PHYSICAL_TABLE,
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 50, -1, -1, false, null),
                            new AttributeMeta("token", ColumnType.UUID, -1, -1, -1, false, null),
                            new AttributeMeta("required", ColumnType.UUID, -1, -1, -1, true, null)),
                    List.of());

    private static final UUID FIRST = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID SECOND = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID THIRD = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID REQUIRED = UUID.fromString("99999999-9999-4999-8999-999999999999");

    private static TableController<ProbeEntity> controller;
    private static CrudExecutor executor;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        EntityRegistry.register(ProbeEntity.class, TABLE);
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeAccess());
        EntityRegistry.registerFieldNames(
                ProbeEntity.class,
                Map.of("label", "label", "token", "token", "required", "required"));
        executor = new CrudExecutor(DIALECT, new TransactionContext(new ItDataSource()), "");
        controller = new TableController<>(ProbeEntity.class, executor);
    }

    @BeforeEach
    void createTable(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(TABLE))) {
                statement.execute(ddl);
            }
        }
    }

    // ---- physical type ----

    @Test
    void theColumnIsTheNativeUuidType(Connection connection) throws SQLException {
        assertThat(physicalType(connection, "token")).isEqualTo("uuid");
        assertThat(physicalType(connection, "required")).isEqualTo("uuid");
    }

    // ---- save / load ----

    @Test
    void aSavedUuidLoadsBackEqual() {
        UUID value = UUID.randomUUID();
        ProbeEntity saved = probe("round-trip", value);

        executor.save(saved);
        ProbeEntity loaded =
                executor.get(ProbeEntity.class, Objects.requireNonNull(saved.id())).orElseThrow();

        assertThat(loaded.token).isEqualTo(value);
        assertThat(loaded.required).isEqualTo(REQUIRED);
    }

    @Test
    void aSavedUuidIsStoredAsTheNativeValueAndNotAsAnotherText(Connection connection)
            throws SQLException {
        ProbeEntity saved = probe("native", FIRST);

        executor.save(saved);

        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT token = ?::uuid FROM "
                                + PHYSICAL_TABLE
                                + " WHERE label = 'native'")) {
            statement.setString(1, FIRST.toString());
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getBoolean(1)).isTrue();
            }
        }
    }

    @Test
    void aJavaNullIsSqlNullAndReadsBackNull(Connection connection) throws SQLException {
        ProbeEntity saved = probe("absent", null);

        executor.save(saved);
        ProbeEntity loaded =
                executor.get(ProbeEntity.class, Objects.requireNonNull(saved.id())).orElseThrow();

        assertThat(loaded.token).isNull();
        try (Statement statement = connection.createStatement();
                ResultSet rs =
                        statement.executeQuery(
                                "SELECT count(*) FROM "
                                        + PHYSICAL_TABLE
                                        + " WHERE label = 'absent' AND token IS NULL")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getLong(1)).isEqualTo(1L);
        }
    }

    @Test
    void updatingAUuidToNullAndBackRoundTrips() {
        ProbeEntity entity = probe("toggle", FIRST);
        executor.save(entity);
        Long id = Objects.requireNonNull(entity.id());

        entity.token = null;
        executor.save(entity);
        ProbeEntity cleared = executor.get(ProbeEntity.class, id).orElseThrow();
        entity.token = SECOND;
        executor.save(entity);
        ProbeEntity restored = executor.get(ProbeEntity.class, id).orElseThrow();

        assertThat(cleared.token).isNull();
        assertThat(restored.token).isEqualTo(SECOND);
    }

    @Test
    void aNotNullUuidAttributeRejectsNullAsEveryNotNullAttributeDoes() {
        ProbeEntity entity = probe("missing-required", FIRST);
        entity.required = null;

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("required");

        assertThat(controller.count()).isZero();
    }

    @Test
    void theDatabaseItselfRejectsNullInTheNotNullUuidColumn(Connection connection) {
        assertThatThrownBy(
                        () -> {
                            try (Statement statement = connection.createStatement()) {
                                statement.execute(
                                        "INSERT INTO "
                                                + PHYSICAL_TABLE
                                                + " (label) VALUES ('raw')");
                            }
                        })
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("required");
    }

    // ---- conditions ----

    @Test
    void eqByUuidReturnsExactlyTheMatchingRow() {
        executor.save(probe("first", FIRST));
        executor.save(probe("second", SECOND));
        executor.save(probe("third", THIRD));
        executor.save(probe("absent", null));

        List<ProbeEntity> found =
                controller.where(KekropCondition.field("token").eq(SECOND)).fetch();
        long count = controller.where(KekropCondition.field("token").eq(SECOND)).count();

        assertThat(found).extracting(ProbeEntity::label).containsExactly("second");
        assertThat(count).isEqualTo(1);
    }

    @Test
    void notEqByUuidExcludesTheMatchingRow() {
        executor.save(probe("first", FIRST));
        executor.save(probe("second", SECOND));
        executor.save(probe("third", THIRD));

        List<ProbeEntity> found =
                controller.where(KekropCondition.field("token").notEq(SECOND)).fetch();

        assertThat(found)
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("first", "third");
    }

    @Test
    void inByUuidReturnsExactlyTheListedRows() {
        executor.save(probe("first", FIRST));
        executor.save(probe("second", SECOND));
        executor.save(probe("third", THIRD));
        executor.save(probe("absent", null));

        List<ProbeEntity> found =
                controller.where(KekropCondition.field("token").in(FIRST, THIRD)).fetch();
        long count = controller.where(KekropCondition.field("token").in(FIRST, THIRD)).count();

        assertThat(found)
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("first", "third");
        assertThat(count).isEqualTo(2);
    }

    @Test
    void isNullAndIsNotNullSplitTheRowsByPresenceOfTheUuid() {
        executor.save(probe("first", FIRST));
        executor.save(probe("absent", null));

        assertThat(controller.where(KekropCondition.field("token").isNull()).fetch())
                .extracting(ProbeEntity::label)
                .containsExactly("absent");
        assertThat(controller.where(KekropCondition.field("token").isNotNull()).fetch())
                .extracting(ProbeEntity::label)
                .containsExactly("first");
    }

    @Test
    void orderingComparisonsOverUuidsMatchTheRightRows() {
        executor.save(probe("first", FIRST));
        executor.save(probe("second", SECOND));
        executor.save(probe("third", THIRD));

        assertThat(controller.where(KekropCondition.field("token").gt(SECOND)).fetch())
                .extracting(ProbeEntity::label)
                .containsExactly("third");
        assertThat(controller.where(KekropCondition.field("token").gte(SECOND)).fetch())
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("second", "third");
        assertThat(controller.where(KekropCondition.field("token").lt(SECOND)).fetch())
                .extracting(ProbeEntity::label)
                .containsExactly("first");
        assertThat(controller.where(KekropCondition.field("token").lte(SECOND)).fetch())
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("first", "second");
    }

    @Test
    void aTextValueAgainstAUuidAttributeIsRefusedAndNeverParsed() {
        executor.save(probe("first", FIRST));

        assertThatThrownBy(() ->
                        controller
                                .where(KekropCondition.field("token").eq(FIRST.toString()))
                                .fetch())
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("token")
                .hasMessageContaining("UUID");
    }

    @Test
    void likeOnAUuidAttributeIsRefusedAsOnAnyNonTextAttribute() {
        assertThatThrownBy(() -> controller.where(KekropCondition.field("token").like("%1%")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("token")
                .hasMessageContaining("like");
    }

    // ---- helpers ----

    private static @NotNull ProbeEntity probe(@NotNull String label, @Nullable UUID token) {
        ProbeEntity entity = new ProbeEntity();
        entity.label = label;
        entity.token = token;
        entity.required = REQUIRED;
        return entity;
    }

    private static @NotNull String physicalType(
            @NotNull Connection connection, @NotNull String column) throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT format_type(atttypid, atttypmod) FROM pg_attribute "
                                + "WHERE attrelid = ?::regclass AND attname = ?")) {
            statement.setString(1, PHYSICAL_TABLE);
            statement.setString(2, column);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).as("column " + column + " must exist").isTrue();
                return rs.getString(1);
            }
        }
    }

    static final class ProbeEntity implements KekropEntity {
        private @Nullable Long id;
        @Nullable String label;
        @Nullable UUID token;
        @Nullable UUID required;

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
                case "token" -> entity.token;
                case "required" -> entity.required;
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
            entity.token = JdbcValues.uuid(row, "token");
            entity.required = JdbcValues.uuid(row, "required");
            return entity;
        }
    }
}

package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.SortDirection;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.crud.TableController;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.JdbcValues;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

// Pins DATABASE-COLLATION-1, DATABASE-COLLATION-2, DATABASE-POSTGRES-COLLATION-1.
/**
 * Live-database proof that a declared column collation orders text by the rules of its language: one
 * column declared {@code ru-x-icu} and one without are filled with the same five names and sorted
 * through {@code sortedBy}, ascending and descending, and the two columns give two different orders, the
 * declared one equal to {@code ORDER BY ... COLLATE "ru-x-icu"} and no collation named in the query.
 *
 * <p>The entity and its {@link EntityAccess} are hand-written nested types standing in for handler
 * output, the idiom {@code UuidColumnIT} uses; the declared collation is built through {@link
 * ColumnCollationSupport}.
 */
@ExtendWith(PostgresItExtension.class)
class ColumnCollationSortIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String PHYSICAL_TABLE = "collation_sort_probe";

    private static final List<String> NAMES = List.of("Ёж", "Амулет", "ежевика", "Ядро", "Wand");

    private static final List<String> RUSSIAN_ASC =
            List.of("Амулет", "Ёж", "ежевика", "Ядро", "Wand");

    private static TableController<ProbeEntity> controller;
    private static CrudExecutor executor;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        TableMeta table =
                new TableMeta(
                        PHYSICAL_TABLE,
                        SchemaMode.MANAGED,
                        List.of(
                                ColumnCollationSupport.stringColumn("ru_name", 50, "ru-x-icu"),
                                ColumnCollationSupport.stringColumn("plain_name", 50, null)),
                        List.of());
        EntityRegistry.register(ProbeEntity.class, table);
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeAccess());
        EntityRegistry.registerFieldNames(
                ProbeEntity.class, Map.of("ruName", "ru_name", "plainName", "plain_name"));
        executor = new CrudExecutor(DIALECT, new TransactionContext(new ItDataSource()), "");
        controller = new TableController<>(ProbeEntity.class, executor);
    }

    @BeforeEach
    void createTableAndRows(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String ddl :
                    DIALECT.ddl(
                            new SchemaOperation.CreateTable(
                                    EntityRegistry.metaOf(ProbeEntity.class)))) {
                statement.execute(ddl);
            }
        }
        for (String name : NAMES) {
            ProbeEntity entity = new ProbeEntity();
            entity.ruName = name;
            entity.plainName = name;
            executor.save(entity);
        }
    }

    @Test
    void theDeclaredColumnSortsByTheRulesOfItsLanguageAscendingAndDescending() {
        List<String> ascending = ruNames(SortDirection.ASC);
        List<String> descending = ruNames(SortDirection.DESC);

        assertThat(ascending).containsExactlyElementsOf(RUSSIAN_ASC);
        assertThat(descending).containsExactlyElementsOf(RUSSIAN_ASC.reversed());
    }

    @Test
    void theDeclaredOrderEqualsOrderByWithAnExplicitCollateInBothDirections(Connection connection)
            throws SQLException {
        List<String> expectedAscending = orderedBy(connection, "ru_name COLLATE \"ru-x-icu\" ASC");
        List<String> expectedDescending =
                orderedBy(connection, "ru_name COLLATE \"ru-x-icu\" DESC");

        assertThat(ruNames(SortDirection.ASC)).containsExactlyElementsOf(expectedAscending);
        assertThat(ruNames(SortDirection.DESC)).containsExactlyElementsOf(expectedDescending);
    }

    @Test
    void theUndeclaredColumnSortsDifferentlyFromTheDeclaredOneInBothDirections() {
        List<String> declaredAscending = ruNames(SortDirection.ASC);
        List<String> declaredDescending = ruNames(SortDirection.DESC);

        assertThat(plainNames(SortDirection.ASC)).isNotEqualTo(declaredAscending);
        assertThat(plainNames(SortDirection.DESC)).isNotEqualTo(declaredDescending);
    }

    @Test
    void theColumnIsCreatedWithTheDeclaredCollationAndTheOtherWithTheDatabaseDefault(
            Connection connection) throws SQLException {
        String declared =
                ColumnCollationSupport.actualColumnCollation(connection, PHYSICAL_TABLE, "ru_name");
        String undeclared =
                ColumnCollationSupport.actualColumnCollation(
                        connection, PHYSICAL_TABLE, "plain_name");

        assertThat(declared).isEqualTo("ru-x-icu");
        assertThat(undeclared).isEqualTo("default");
    }

    private static @NotNull List<String> ruNames(@NotNull SortDirection direction) {
        return controller.sortedBy("ruName", direction).fetch().stream()
                .map(entity -> entity.ruName)
                .toList();
    }

    private static @NotNull List<String> plainNames(@NotNull SortDirection direction) {
        return controller.sortedBy("plainName", direction).fetch().stream()
                .map(entity -> entity.plainName)
                .toList();
    }

    private static @NotNull List<String> orderedBy(
            @NotNull Connection connection, @NotNull String orderBy) throws SQLException {
        List<String> names = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs =
                        statement.executeQuery(
                                "SELECT ru_name FROM " + PHYSICAL_TABLE + " ORDER BY " + orderBy)) {
            while (rs.next()) {
                names.add(rs.getString(1));
            }
        }
        return names;
    }

    static final class ProbeEntity implements KekropEntity {
        private @Nullable Long id;
        @Nullable String ruName;
        @Nullable String plainName;

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    private static final class ProbeAccess implements EntityAccess<ProbeEntity> {

        @Override
        public @Nullable Object attributeValue(
                @NotNull ProbeEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "ru_name" -> entity.ruName;
                case "plain_name" -> entity.plainName;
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
            throw new UnsupportedOperationException("not exercised: no version column");
        }

        @Override
        public void writeVersion(@NotNull ProbeEntity entity, long version) {
            throw new UnsupportedOperationException("not exercised: no version column");
        }

        @Override
        public @NotNull ProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            ProbeEntity entity = new ProbeEntity();
            entity.id = row.getLong("id");
            entity.ruName = JdbcValues.string(row, "ru_name");
            entity.plainName = JdbcValues.string(row, "plain_name");
            return entity;
        }
    }
}

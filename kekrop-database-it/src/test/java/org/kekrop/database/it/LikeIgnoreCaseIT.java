package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.LikePattern;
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

// Pins DATABASE-CONDITION-16, DATABASE-PATTERN-1, DATABASE-PATTERN-2, DATABASE-POSTGRES-WHERE-17.
/**
 * Task #888: {@code likeIgnoreCase} ({@code ILIKE}) and the {@link LikePattern} escape helper against a
 * real PostgreSQL, through the public {@link TableController} {@code where(...)} path. The rows are
 * {@code Elf}, {@code ELF}, {@code half-elf}, {@code dwarf} and the wildcard look-alikes {@code a%b},
 * {@code axb}, {@code a_b}, {@code a\b}; the escaped patterns must match literally, with the backslash as
 * the escape character as the dialect renders it (no {@code ESCAPE} clause).
 *
 * <p>The entity and its {@link EntityAccess} are hand-written nested types standing in for handler output,
 * the same idiom {@link WhereValueTypedBindIT} uses.
 */
@ExtendWith(PostgresItExtension.class)
class LikeIgnoreCaseIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final TableMeta TABLE =
            new TableMeta(
                    "like_ignore_case_probe",
                    SchemaMode.MANAGED,
                    List.of(new AttributeMeta("label", ColumnType.STRING, 50, -1, -1, false, null)),
                    List.of());

    private static CrudExecutor executor;
    private static TableController<ProbeEntity> controller;

    @BeforeAll
    static void registerEntityAndBuildExecutor() {
        EntityRegistry.register(ProbeEntity.class, TABLE);
        EntityRegistry.registerAccess(ProbeEntity.class, new ProbeAccess());
        EntityRegistry.registerFieldNames(ProbeEntity.class, Map.of("label", "label"));
        executor = new CrudExecutor(DIALECT, new TransactionContext(new ItDataSource()), "");
        controller = new TableController<>(ProbeEntity.class, executor);
    }

    @BeforeEach
    void recreateTableAndSeedRows(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String ddl : DIALECT.ddl(new SchemaOperation.CreateTable(TABLE))) {
                statement.execute(ddl);
            }
        }
        for (String label :
                List.of("Elf", "ELF", "half-elf", "dwarf", "a%b", "axb", "a_b", "a\\b")) {
            executor.save(row(label));
        }
    }

    @Test
    void likeIgnoreCaseContainsElfReturnsExactlyTheThreeElfRows() {
        List<ProbeEntity> found =
                controller
                        .where(
                                KekropCondition.field("label")
                                        .likeIgnoreCase(LikePattern.contains("elf")))
                        .fetch();

        assertThat(found)
                .extracting(ProbeEntity::label)
                .containsExactlyInAnyOrder("Elf", "ELF", "half-elf");
    }

    @Test
    void likeIgnoreCaseContainsPercentReturnsOnlyThePercentRow() {
        List<ProbeEntity> found =
                controller
                        .where(
                                KekropCondition.field("label")
                                        .likeIgnoreCase(LikePattern.contains("%")))
                        .fetch();

        assertThat(found).extracting(ProbeEntity::label).containsExactly("a%b");
    }

    @Test
    void likeIgnoreCaseContainsUnderscoreReturnsOnlyTheUnderscoreRow() {
        List<ProbeEntity> found =
                controller
                        .where(
                                KekropCondition.field("label")
                                        .likeIgnoreCase(LikePattern.contains("_")))
                        .fetch();

        assertThat(found).extracting(ProbeEntity::label).containsExactly("a_b");
    }

    @Test
    void likeIgnoreCaseContainsBackslashReturnsOnlyTheBackslashRow() {
        List<ProbeEntity> found =
                controller
                        .where(
                                KekropCondition.field("label")
                                        .likeIgnoreCase(LikePattern.contains("\\")))
                        .fetch();

        assertThat(found).extracting(ProbeEntity::label).containsExactly("a\\b");
    }

    @Test
    void likeIgnoreCaseCountAgreesWithFetch() {
        long count =
                controller
                        .where(
                                KekropCondition.field("label")
                                        .likeIgnoreCase(LikePattern.contains("ELF")))
                        .count();

        assertThat(count).isEqualTo(3);
    }

    @Test
    void likeContainsStaysCaseSensitive() {
        List<ProbeEntity> found =
                controller
                        .where(KekropCondition.field("label").like(LikePattern.contains("Elf")))
                        .fetch();

        assertThat(found).extracting(ProbeEntity::label).containsExactly("Elf");
    }

    @Test
    void likeWithEscapedWildcardsMatchesLiterally() {
        List<ProbeEntity> found =
                controller
                        .where(KekropCondition.field("label").like(LikePattern.contains("%")))
                        .fetch();

        assertThat(found).extracting(ProbeEntity::label).containsExactly("a%b");
    }

    private static @NotNull ProbeEntity row(@NotNull String label) {
        ProbeEntity entity = new ProbeEntity();
        entity.label = label;
        return entity;
    }

    static final class ProbeEntity implements KekropEntity {
        private @Nullable Long id;
        @Nullable String label;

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
            if ("label".equals(attributeName)) {
                return entity.label;
            }
            throw new IllegalStateException("no mapping for attribute '" + attributeName + "'");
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
            return entity;
        }
    }
}

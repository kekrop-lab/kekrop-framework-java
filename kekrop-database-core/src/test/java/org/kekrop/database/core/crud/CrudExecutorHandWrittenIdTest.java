package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropOptimisticLockException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * Pins DATABASE-ENTITY-14: {@code save()} calls whatever {@code id()} the entity declares, so a hand-written
 * {@code id()} that ignores the id the framework writes back picks the wrong branch.
 */
@DisplayName("CrudExecutor with a hand-written id()")
class CrudExecutorHandWrittenIdTest {

    /** Its {@code id()} reads a field nothing ever writes, so it stays {@code null}. */
    private static final class NeverWrittenIdEntity implements KekropEntity {
        private long writtenBack = -1L;

        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    /** Its {@code id()} returns a fixed non-null sentinel whatever the framework writes back. */
    private static final class SentinelIdEntity implements KekropEntity {
        @Override
        public @NotNull Long id() {
            return -1L;
        }
    }

    private static final class Access<T extends KekropEntity> implements EntityAccess<T> {
        @Override
        public @Nullable Object attributeValue(@NotNull T entity, @NotNull String attributeName) {
            return null;
        }

        @Override
        public void writeId(@NotNull T entity, long id) {
            if (entity instanceof NeverWrittenIdEntity never) {
                never.writtenBack = id;
            }
        }

        @Override
        public @Nullable Long versionValue(@NotNull T entity) {
            return null;
        }

        @Override
        public void writeVersion(@NotNull T entity, long version) {}

        @Override
        public @NotNull T fromRow(@NotNull ResultSet row) {
            throw new UnsupportedOperationException("not exercised");
        }
    }

    @BeforeAll
    static void register() {
        TableMeta meta = new TableMeta("hand_written_id", SchemaMode.MANAGED, List.of(), List.of());
        EntityRegistry.register(NeverWrittenIdEntity.class, meta);
        EntityRegistry.registerAccess(NeverWrittenIdEntity.class, new Access<>());
        EntityRegistry.register(
                SentinelIdEntity.class,
                new TableMeta("hand_written_sentinel", SchemaMode.MANAGED, List.of(), List.of()));
        EntityRegistry.registerAccess(SentinelIdEntity.class, new Access<>());
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        return new CrudExecutor(
                new TestDialect(), new TransactionContext(FakeConnection.dataSource(script)), "");
    }

    @Test
    @DisplayName(
            "an id() that stays null makes every save() insert again, although the key is written back")
    void anIdThatStaysNullMakesEverySaveInsert() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 7L));
        NeverWrittenIdEntity entity = new NeverWrittenIdEntity();
        CrudExecutor executor = executor(script);

        executor.save(entity);
        executor.save(entity);

        assertThat(entity.writtenBack).isEqualTo(7L);
        assertThat(script.executedSql)
                .hasSize(2)
                .allSatisfy(sql -> assertThat(sql).startsWith("INSERT INTO"));
    }

    @Test
    @DisplayName(
            "a fixed sentinel id() sends save() to an UPDATE matching zero rows, which throws "
                    + "KekropOptimisticLockException")
    void aSentinelIdSendsSaveToAnUpdateThatMatchesNothing() {
        Script script = new Script();
        script.updateCount = 0;
        CrudExecutor executor = executor(script);

        assertThatThrownBy(() -> executor.save(new SentinelIdEntity()))
                .isInstanceOfSatisfying(
                        KekropOptimisticLockException.class,
                        e -> {
                            assertThat(e.entityClass()).isEqualTo(SentinelIdEntity.class);
                            assertThat(e.id()).isEqualTo(-1L);
                        });
        assertThat(script.executedSql).hasSize(1);
        assertThat(script.executedSql.getFirst()).startsWith("UPDATE").endsWith("WHERE id = ?");
    }
}

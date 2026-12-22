package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropOptimisticLockException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-LOCKING-3, DATABASE-CORE-LOCKING-4, DATABASE-CORE-LOCKING-7.
/**
 * Bucket-A contract oracle for {@link CrudExecutor}'s optimistic-locking version check:
 * the UPDATE statement shape (both the non-{@code NULL} and the {@code NULL}-version predicate),
 * the zero-rows-affected conflict throwing {@link KekropOptimisticLockException}, the in-memory version
 * advance, the never-synchronised fail-fast, INSERT's literal-{@code 1} seeding, and that DELETE stays
 * completely unaffected. Runs against the same fake-JDBC rig as {@link CrudExecutorTest}, through a
 * real {@link TestDialect} and {@link VersionedEntityAccess} — never Mockito, same rationale as {@link
 * CrudExecutorTest}'s own Javadoc.
 */
@DisplayName("CrudExecutor — optimistic-locking version check")
class CrudExecutorVersionTest {

    private static final TableMeta META =
            new TableMeta(
                    "versioned_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null),
                            // Mirrors own "version" AttributeMeta shape exactly: LONG, no
                            // length/precision/scale, nullable uniformly, never a reference.
                            new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(VersionedEntity.class, META);
        EntityRegistry.registerAccess(VersionedEntity.class, new VersionedEntityAccess());
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        return new CrudExecutor(new TestDialect(), transactionContext, "");
    }

    @Test
    @DisplayName(
            "save() UPDATE with a known current version issues UPDATE ... SET ..., version = ? "
                    + "WHERE id = ? AND version = ?, binding the NEW version (current + 1) into SET and the "
                    + "CURRENT version into the trailing predicate")
    void updateWithKnownVersionBindsNewVersionInSetAndCurrentVersionInPredicate() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        VersionedEntity entity = new VersionedEntity(7L, "Grace", 3L);

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly(
                        "UPDATE versioned_entity SET name = ?, version = ? WHERE id = ? AND version = ?");
        assertThat(script.lastBinds()).containsExactly("Grace", 4L, 7L, 3L);
    }

    @Test
    @DisplayName(
            "save() UPDATE with a NULL current version (an earlier row) issues UPDATE ... WHERE "
                    + "id = ? AND version IS NULL — no trailing bind for the predicate, and SET seeds version 1 "
                    + "as the first versioned write")
    void updateWithNullVersionUsesIsNullPredicate() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        VersionedEntity entity = new VersionedEntity(7L, "Grace", null);

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly(
                        "UPDATE versioned_entity SET name = ?, version = ? WHERE id = ? AND version IS NULL");
        assertThat(script.lastBinds()).containsExactly("Grace", 1L, 7L);
    }

    @Test
    @DisplayName(
            "save() UPDATE affecting 0 rows under the version predicate throws "
                    + "KekropOptimisticLockException, carrying the entity class and id via its typed accessors "
                    + "— a concurrent writer already advanced the row (or deleted it) since this entity was "
                    + "last synchronised")
    void updateAffectingZeroRowsThrowsOptimisticLockException() {
        Script script = new Script();
        script.updateCount = 0;
        CrudExecutor executor = executor(script);
        VersionedEntity entity = new VersionedEntity(7L, "Grace", 3L);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOfSatisfying(
                        KekropOptimisticLockException.class,
                        exception -> {
                            assertThat(exception.entityClass()).isEqualTo(VersionedEntity.class);
                            assertThat(exception.id()).isEqualTo(7L);
                        });
    }

    @Test
    @DisplayName(
            "save() UPDATE success advances the entity's own in-memory version to current + 1, via "
                    + "writeVersion — a second save() in the same session needs no re-read")
    void updateSuccessAdvancesInMemoryVersion() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        VersionedEntity entity = new VersionedEntity(7L, "Grace", 3L);

        executor.save(entity);

        assertThat(entity.version()).isEqualTo(4L);
    }

    @Test
    @DisplayName(
            "save() UPDATE on a never-synchronised entity (id pushed in by hand, version never "
                    + "read off the database) still fails loudly: its fabricated id/version pair matches no "
                    + "real row, so the SAME zero-rows-affected check throws KekropOptimisticLockException — no "
                    + "separate mechanism needed (Cost: zero extra queries)")
    void updateOnNeverSynchronisedEntityFailsLoudly() {
        Script script = new Script();
        script.updateCount = 0; // the fabricated id/version pair matches no real row
        CrudExecutor executor = executor(script);
        VersionedEntity handAssembled = new VersionedEntity(999L, "Ghost", null);

        assertThatThrownBy(() -> executor.save(handAssembled))
                .isInstanceOf(KekropOptimisticLockException.class)
                .hasMessageContaining(VersionedEntity.class.getName())
                .hasMessageContaining("999");
    }

    @Test
    @DisplayName(
            "save() INSERT seeds the implicit version column with the literal 1, superseding the "
                    + "typed SQL NULL left as its own scope's interim value, and advances the entity's own "
                    + "in-memory version to 1")
    void insertSeedsVersionAsLiteralOne() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 42L));
        CrudExecutor executor = executor(script);
        VersionedEntity entity = new VersionedEntity(null, "Ada", null);

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly("INSERT INTO versioned_entity (name, version) VALUES (?, ?)");
        assertThat(script.lastBinds()).containsExactly("Ada", 1L);
        assertThat(entity.version()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "delete() stays completely unaffected by the version column — no predicate, no version "
                    + "read, exactly the same DELETE ... WHERE id = ? as any other entity")
    void deleteIsUnaffectedByVersion() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        VersionedEntity entity = new VersionedEntity(9L, "Ada", 5L);

        executor.delete(entity);

        assertThat(script.executedSql).containsExactly("DELETE FROM versioned_entity WHERE id = ?");
        assertThat(script.lastBinds()).containsExactly(9L);
    }
}

package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropConstraintViolationException;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropOptimisticLockException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-TIMESTAMPS-1, DATABASE-CORE-TIMESTAMPS-2, DATABASE-CORE-TIMESTAMPS-3,
// DATABASE-CORE-TIMESTAMPS-4, DATABASE-CORE-TIMESTAMPS-5.
/**
 * Bucket-A contract oracle for {@code CrudExecutor}'s write-path stamping of the two
 * framework-owned timestamp columns, {@code created_at}/{@code updated_at}: one shared {@link Instant}
 * bound for both at INSERT, only {@code updated_at} re-stamped at UPDATE ({@code created_at}
 * round-trips through the ordinary per-attribute path unchanged there), the {@code notNull} pre-check
 * never evaluating either column despite both being declared {@code notNull} here (exactly like the
 * schema's own real {@code NOT NULL} constraint, item 5), and no write-back on a failed statement.
 * Runs against the same fake-JDBC rig as {@link CrudExecutorTest}/{@link CrudExecutorVersionTest},
 * through a real {@link TestDialect} and {@link TimestampedEntityAccess} — never Mockito, same
 * rationale as {@link CrudExecutorTest}'s own Javadoc.
 *
 * <p>The "flags off" case — a table with neither column, byte-for-byte the earlier shape — is not
 * re-tested here: every assertion in {@link CrudExecutorTest} and {@link CrudExecutorVersionTest}
 * already runs against a {@code TableMeta} carrying neither attribute, exactly the same "opt-in per
 * table, existing coverage stays untouched" precedent {@link VersionedEntity}'s own Javadoc records for
 * .
 */
@DisplayName("CrudExecutor — created_at/updated_at write-path stamping")
class CrudExecutorTimestampTest {

    private static final TableMeta META =
            new TableMeta(
                    "timestamped_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null),
                            // NOT NULL in the schema by construction (item 5's own premise) — the
                            // notNull
                            // pre-check must still never evaluate either of these, since a fresh
                            // entity's own
                            // fields are null right up until CrudExecutor stamps them.
                            // createdAtColumn/
                            // updatedAtColumn are the explicit framework-owned markers
                            // — hand-set here standing in for the handler slice that will
                            // populate them from @Table(createdAt/updatedAt); CrudExecutor must
                            // decide by this
                            // marker, never by the attribute's name alone.
                            new AttributeMeta(
                                    "created_at",
                                    ColumnType.TIMESTAMP,
                                    -1,
                                    -1,
                                    -1,
                                    true,
                                    null,
                                    true,
                                    false),
                            new AttributeMeta(
                                    "updated_at",
                                    ColumnType.TIMESTAMP,
                                    -1,
                                    -1,
                                    -1,
                                    true,
                                    null,
                                    false,
                                    true)),
                    List.of());

    /**
     * The regression fixture's {@code TableMeta} (review , thread) — its {@code
     * created_at}/{@code updated_at} attributes use the UNMARKED (compatibility-constructor) shape, the
     * same shape every earlier {@code AttributeMeta} across the codebase has, and the same shape the
     * {@code kekrop-database-e2e} {@code AuditedItem} sample entity's own two same-named attributes have.
     * {@code created_at} is declared {@code notNull} (mirroring {@code AuditedItem.createdAt}'s own
     * {@code @Attribute(notNull = true)}, populated by that entity's own {@code @BeforeInsert} hook, not
     * by {@code CrudExecutor}); {@code updated_at} is not, since {@code AuditedItem}'s own semantics keep
     * it {@code null} until the entity's first update.
     */
    private static final TableMeta UNMARKED_META =
            new TableMeta(
                    "user_owned_timestamp_named_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta(
                                    "created_at", ColumnType.TIMESTAMP, -1, -1, -1, true, null),
                            new AttributeMeta(
                                    "updated_at", ColumnType.TIMESTAMP, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(TimestampedEntity.class, META);
        EntityRegistry.registerAccess(TimestampedEntity.class, new TimestampedEntityAccess());
        EntityRegistry.register(UserOwnedTimestampNamedEntity.class, UNMARKED_META);
        EntityRegistry.registerAccess(
                UserOwnedTimestampNamedEntity.class, new UserOwnedTimestampNamedEntityAccess());
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        return new CrudExecutor(new TestDialect(), transactionContext, "");
    }

    @Test
    @DisplayName(
            "save() INSERT binds both created_at and updated_at with ONE identical, microsecond-"
                    + "truncated Instant, and writes both back into the entity only after the INSERT is "
                    + "confirmed to have returned a generated key — the notNull pre-check does not reject the "
                    + "fresh entity's own still-null fields beforehand")
    void insertStampsBothColumnsWithOneIdenticalInstantAndWritesBothBack() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 42L));
        CrudExecutor executor = executor(script);
        TimestampedEntity entity = new TimestampedEntity(null, "Ada", null, null);

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly(
                        "INSERT INTO timestamped_entity (name, created_at, updated_at) VALUES (?, ?, ?)");
        List<Object> binds = script.lastBinds();
        assertThat(binds).hasSize(3);
        assertThat(binds.get(0)).isEqualTo("Ada");
        assertThat(binds.get(1)).isInstanceOf(Timestamp.class).isEqualTo(binds.get(2));

        assertThat(entity.createdAt()).isNotNull();
        assertThat(entity.updatedAt()).isNotNull();
        assertThat(entity.createdAt()).isEqualTo(entity.updatedAt());
        assertThat(((Timestamp) binds.get(1)).toInstant()).isEqualTo(entity.createdAt());
        // Truncated to microseconds (the PostgreSQL timestamp resolution) — the sub-microsecond
        // tail is
        // always zero.
        assertThat(entity.createdAt().getNano() % 1_000).isZero();
    }

    @Test
    @DisplayName(
            "save() UPDATE re-stamps ONLY updated_at with a fresh Instant, writing it back after "
                    + "success — created_at is never rewritten: it round-trips the entity's own already-known "
                    + "value unchanged, through the ordinary per-attribute bind path, and is never written back")
    void updateStampsOnlyUpdatedAtCreatedAtRoundTripsUnchanged() {
        Instant existingCreatedAt = Instant.parse("2020-01-01T00:00:00.123456Z");
        Instant existingUpdatedAt = Instant.parse("2020-01-01T00:00:00.654321Z");
        Script script = new Script();
        CrudExecutor executor = executor(script);
        TimestampedEntity entity =
                new TimestampedEntity(7L, "Grace", existingCreatedAt, existingUpdatedAt);

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly(
                        "UPDATE timestamped_entity SET name = ?, created_at = ?, updated_at = ? WHERE id = ?");
        List<Object> binds = script.lastBinds();
        assertThat(binds).hasSize(4);
        assertThat(binds.get(0)).isEqualTo("Grace");
        // created_at: the SAME (unmodified) value the entity already carried — CrudExecutor never
        // supplies a createdAtOverride on the UPDATE path.
        assertThat(binds.get(1)).isEqualTo(Timestamp.from(existingCreatedAt));
        // updated_at: a genuinely NEW stamp, strictly after the old one.
        assertThat(binds.get(2)).isInstanceOf(Timestamp.class);
        Instant boundUpdatedAt = ((Timestamp) binds.get(2)).toInstant();
        assertThat(boundUpdatedAt).isAfter(existingUpdatedAt);
        assertThat(binds.get(3)).isEqualTo(7L);

        // Write-back: created_at untouched, updated_at advanced to the freshly bound stamp.
        assertThat(entity.createdAt()).isEqualTo(existingCreatedAt);
        assertThat(entity.updatedAt()).isEqualTo(boundUpdatedAt);
    }

    @Test
    @DisplayName(
            "save() INSERT that fails to return a generated key writes back neither created_at nor "
                    + "updated_at")
    void insertFailureLeavesNoWriteBack() {
        Script script =
                new Script(); // generatedKeyRows stays empty: getGeneratedKeys().next() == false
        CrudExecutor executor = executor(script);
        TimestampedEntity entity = new TimestampedEntity(null, "Ada", null, null);

        assertThatThrownBy(() -> executor.save(entity)).isInstanceOf(KekropDatabaseException.class);

        assertThat(entity.createdAt()).isNull();
        assertThat(entity.updatedAt()).isNull();
    }

    @Test
    @DisplayName("save() UPDATE affecting 0 rows writes back neither created_at nor updated_at")
    void updateFailureLeavesNoWriteBack() {
        Instant existingCreatedAt = Instant.parse("2020-01-01T00:00:00.123456Z");
        Instant existingUpdatedAt = Instant.parse("2020-01-01T00:00:00.654321Z");
        Script script = new Script();
        script.updateCount = 0;
        CrudExecutor executor = executor(script);
        TimestampedEntity entity =
                new TimestampedEntity(7L, "Grace", existingCreatedAt, existingUpdatedAt);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropOptimisticLockException.class);

        assertThat(entity.createdAt()).isEqualTo(existingCreatedAt);
        assertThat(entity.updatedAt()).isEqualTo(existingUpdatedAt);
    }

    @Test
    @DisplayName(
            "save() INSERT never rejects a fresh entity over its own still-null created_at/"
                    + "updated_at, even though both are declared notNull here — the pre-check skips both "
                    + "framework-owned columns unconditionally")
    void notNullPreCheckNeverEvaluatesFrameworkOwnedTimestampColumns() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        CrudExecutor executor = executor(script);
        TimestampedEntity entity = new TimestampedEntity(null, "Ada", null, null);

        assertThatCode(() -> executor.save(entity)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "save() INSERT never stamps an unmarked attribute merely NAMED created_at/updated_at — "
                    + "the kekrop-database-e2e AuditedItem collision: "
                    + "CrudExecutor round-trips the entity's own already-known created_at unchanged, leaves "
                    + "updated_at null (never auto-stamped), and never calls writeCreatedAt/writeUpdatedAt")
    void insertNeverStampsAnUnmarkedAttributeMerelyNamedLikeAFrameworkOwnedColumn() {
        Instant ownCreatedAt = Instant.parse("2020-01-01T00:00:00.123456Z");
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 99L));
        CrudExecutor executor = executor(script);
        UserOwnedTimestampNamedEntity entity =
                new UserOwnedTimestampNamedEntity(null, ownCreatedAt, null);

        // UserOwnedTimestampNamedEntityAccess.writeCreatedAt/writeUpdatedAt throw
        // UnsupportedOperationException if ever called — a call would itself fail this test,
        // proving
        // CrudExecutor never treats this entity's own attributes as the framework-owned columns.
        executor.save(entity);

        List<Object> binds = script.lastBinds();
        assertThat(binds).hasSize(2);
        // Round-tripped through the ordinary per-attribute bind path, unchanged — never overridden
        // with a
        // freshly computed Instant.
        assertThat(binds.get(0)).isEqualTo(Timestamp.from(ownCreatedAt));
        assertThat(binds.get(1)).isEqualTo(new NullBind(Types.TIMESTAMP));

        assertThat(entity.createdAtField()).isEqualTo(ownCreatedAt);
        assertThat(entity.updatedAtField()).isNull();
    }

    @Test
    @DisplayName(
            "save() INSERT still enforces the real notNull constraint on a user attribute merely "
                    + "NAMED created_at — the second half of the same collision: the pre-check must not silently "
                    + "skip it just because its name matches a framework-owned column")
    void notNullPreCheckStillEvaluatesAnUnmarkedAttributeMerelyNamedLikeAFrameworkOwnedColumn() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        UserOwnedTimestampNamedEntity entity = new UserOwnedTimestampNamedEntity(null, null, null);

        assertThatThrownBy(() -> executor.save(entity))
                .isInstanceOf(KekropConstraintViolationException.class)
                .hasMessageContaining("created_at");
    }
}

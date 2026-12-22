package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-EXTERNALID-1, DATABASE-CORE-EXTERNALID-2, DATABASE-CORE-EXTERNALID-3,
// DATABASE-CORE-EXTERNALID-5.
/**
 * Bucket-A contract oracle for {@code CrudExecutor}'s/write-path generation of the
 * framework-owned {@code external_id} column: a fresh UUIDv7 bound and written back only on INSERT, the
 * {@code UPDATE} SET clause never even mentioning the column, the {@code notNull} pre-check never
 * evaluating it despite it being declared {@code notNull} here (exactly like {@code created_at}/{@code
 * updated_at}'s own precedent), and {@code getByExternalId}'s flag-off fail-fast plus found/not-found
 * outcomes. Runs against the same fake-JDBC rig as {@link CrudExecutorTest}/{@link
 * CrudExecutorVersionTest}/{@link CrudExecutorTimestampTest}, through a real {@link TestDialect} and
 * {@link ExternalIdEntityAccess} — never Mockito, same rationale as those siblings' own Javadoc.
 *
 * <p>The canonical UUIDv7 format is asserted against RFC 9562 §5.7's own fixed nibble positions: version
 * {@code 7} at the 13th hex digit, variant {@code 8|9|a|b} at the 17th.
 *
 * <p>The "flag off" case — a table with no {@code external_id} attribute at all, byte-for-byte the
 * earlier shape — is not re-tested here: every assertion in every OTHER {@code CrudExecutor*Test} in
 * this package already runs against a {@code TableMeta} carrying no such attribute, the same "opt-in per
 * table, existing coverage stays untouched" precedent {@link CrudExecutorTimestampTest}'s own Javadoc
 * records for.
 */
@DisplayName("CrudExecutor — external_id write-path generation")
class CrudExecutorExternalIdTest {

    private static final String UUID_V7_PATTERN =
            "^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$";

    private static final TableMeta META =
            new TableMeta(
                    "external_id_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null),
                            // NOT NULL in the schema by construction (mirroring item 5's own
                            // created_at/
                            // updated_at precedent) — the notNull pre-check must still never
                            // evaluate it, since a
                            // fresh entity's own field is null right up until CrudExecutor
                            // generates it.
                            // externalIdColumn is the explicit framework-owned marker — hand-set
                            // here
                            // standing in for the future handler slice that will populate it from
                            // @Table(externalId = true).
                            new AttributeMeta(
                                    "external_id",
                                    ColumnType.STRING,
                                    36,
                                    -1,
                                    -1,
                                    true,
                                    null,
                                    false,
                                    false,
                                    true,
                                    null)),
                    List.of());

    /** No {@code external_id} attribute at all — {@link #getByExternalIdFailsFastWhenTableHasNoExternalIdColumn}. */
    private static final TableMeta PLAIN_META =
            new TableMeta(
                    "plain_entity_for_external_id_test",
                    SchemaMode.MANAGED,
                    List.of(new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(ExternalIdEntity.class, META);
        EntityRegistry.registerAccess(ExternalIdEntity.class, new ExternalIdEntityAccess());
        EntityRegistry.register(PlainEntityForExternalIdTest.class, PLAIN_META);
        EntityRegistry.registerAccess(
                PlainEntityForExternalIdTest.class, new PlainEntityForExternalIdTestAccess());
    }

    private static @NotNull CrudExecutor executor(@NotNull Script script) {
        TransactionContext transactionContext =
                new TransactionContext(FakeConnection.dataSource(script));
        return new CrudExecutor(new TestDialect(), transactionContext, "");
    }

    @Test
    @DisplayName(
            "save() INSERT binds a freshly generated canonical UUIDv7 for external_id and writes it "
                    + "back into the entity only after the INSERT is confirmed to have returned a generated key — "
                    + "the notNull pre-check does not reject the fresh entity's own still-null field beforehand")
    void insertGeneratesAndBindsAFreshUuidV7AndWritesItBackAfterConfirmedSuccess() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 42L));
        CrudExecutor executor = executor(script);
        ExternalIdEntity entity = new ExternalIdEntity(null, "Ada", null);

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly(
                        "INSERT INTO external_id_entity (name, external_id) VALUES (?, ?)");
        List<Object> binds = script.lastBinds();
        assertThat(binds).hasSize(2);
        assertThat(binds.get(0)).isEqualTo("Ada");
        assertThat(binds.get(1)).isInstanceOf(String.class).asString().matches(UUID_V7_PATTERN);

        assertThat(entity.externalId()).isEqualTo(binds.get(1));
    }

    @Test
    @DisplayName(
            "save() UPDATE never binds or rewrites external_id — the column is excluded from the SET "
                    + "clause entirely, not merely round-tripped unchanged: the entity's own already-known value "
                    + "is left untouched")
    void updateNeverBindsOrRewritesExternalId() {
        Script script = new Script();
        CrudExecutor executor = executor(script);
        ExternalIdEntity entity =
                new ExternalIdEntity(7L, "Grace", "01890a5d-ac96-774b-bcce-b302099a8057");

        executor.save(entity);

        assertThat(script.executedSql)
                .containsExactly("UPDATE external_id_entity SET name = ? WHERE id = ?");
        List<Object> binds = script.lastBinds();
        assertThat(binds).containsExactly("Grace", 7L);

        // Untouched: CrudExecutor never calls writeExternalId on the UPDATE path
        // (ExternalIdEntityAccess's
        // own writeExternalId, if ever called here, would have overwritten this with whatever value
        // was
        // passed — this assertion is exact-value, not merely non-null, so any spurious call is
        // caught).
        assertThat(entity.externalId()).isEqualTo("01890a5d-ac96-774b-bcce-b302099a8057");
    }

    @Test
    @DisplayName("save() INSERT that fails to return a generated key writes back no external_id")
    void insertFailureLeavesNoWriteBack() {
        Script script =
                new Script(); // generatedKeyRows stays empty: getGeneratedKeys().next() == false
        CrudExecutor executor = executor(script);
        ExternalIdEntity entity = new ExternalIdEntity(null, "Ada", null);

        assertThatThrownBy(() -> executor.save(entity)).isInstanceOf(KekropDatabaseException.class);

        assertThat(entity.externalId()).isNull();
    }

    @Test
    @DisplayName(
            "save() INSERT never rejects a fresh entity over its own still-null external_id, even "
                    + "though it is declared notNull here — the pre-check skips this framework-owned column "
                    + "unconditionally")
    void notNullPreCheckNeverEvaluatesExternalId() {
        Script script = new Script();
        script.generatedKeyRows.add(Map.of("id", 1L));
        CrudExecutor executor = executor(script);
        ExternalIdEntity entity = new ExternalIdEntity(null, "Ada", null);

        assertThatCode(() -> executor.save(entity)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("two INSERTs against the same CrudExecutor generate two different external ids")
    void twoInsertsGenerateTwoDifferentExternalIds() {
        Script firstScript = new Script();
        firstScript.generatedKeyRows.add(Map.of("id", 1L));
        CrudExecutor executor = executor(firstScript);
        ExternalIdEntity first = new ExternalIdEntity(null, "Ada", null);
        executor.save(first);

        Script secondScript = new Script();
        secondScript.generatedKeyRows.add(Map.of("id", 2L));
        CrudExecutor secondExecutor = executor(secondScript);
        ExternalIdEntity second = new ExternalIdEntity(null, "Grace", null);
        secondExecutor.save(second);

        assertThat(first.externalId()).isNotEqualTo(second.externalId());
    }

    // --- getByExternalId -------------------------------------------------

    @Test
    @DisplayName(
            "getByExternalId() fails fast with KekropDatabaseException for a table without the "
                    + "external_id column — never an empty Optional, which would hide a misconfiguration behind "
                    + "the ordinary \"not found\" outcome")
    void getByExternalIdFailsFastWhenTableHasNoExternalIdColumn() {
        Script script = new Script();
        CrudExecutor executor = executor(script);

        assertThatThrownBy(
                        () -> executor.getByExternalId(PlainEntityForExternalIdTest.class, "any"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PlainEntityForExternalIdTest.class.getName());
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName(
            "getByExternalId() renders a WHERE external_id = ? select and materializes the matching "
                    + "row")
    void getByExternalIdRendersWhereClauseAndMaterializesMatch() {
        Script script = new Script();
        script.queryRows.add(
                Map.of(
                        "id",
                        42L,
                        "name",
                        "Ada",
                        "external_id",
                        "01890a5d-ac96-774b-bcce-b302099a8057"));
        CrudExecutor executor = executor(script);

        Optional<ExternalIdEntity> found =
                executor.getByExternalId(
                        ExternalIdEntity.class, "01890a5d-ac96-774b-bcce-b302099a8057");

        assertThat(script.executedSql)
                .containsExactly(
                        "SELECT * FROM external_id_entity WHERE external_id = ? ORDER BY id ASC");
        assertThat(script.lastBinds()).containsExactly("01890a5d-ac96-774b-bcce-b302099a8057");
        assertThat(found).isPresent();
        assertThat(found.get().name()).isEqualTo("Ada");
        assertThat(found.get().externalId()).isEqualTo("01890a5d-ac96-774b-bcce-b302099a8057");
    }

    @Test
    @DisplayName(
            "getByExternalId() returns Optional.empty() when no row matches — the ordinary \"not "
                    + "found\" outcome, not an exception")
    void getByExternalIdReturnsEmptyWhenNoRowMatches() {
        Script script = new Script(); // queryRows stays empty
        CrudExecutor executor = executor(script);

        Optional<ExternalIdEntity> found =
                executor.getByExternalId(ExternalIdEntity.class, "does-not-exist");

        assertThat(found).isEmpty();
    }

    /** Minimal fixture for {@link #getByExternalIdFailsFastWhenTableHasNoExternalIdColumn}. */
    private static final class PlainEntityForExternalIdTest implements KekropEntity {
        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    private static final class PlainEntityForExternalIdTestAccess
            implements EntityAccess<PlainEntityForExternalIdTest> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull PlainEntityForExternalIdTest entity, @NotNull String attributeName) {
            throw new UnsupportedOperationException(
                    "not exercised: getByExternalId() fails before any SQL");
        }

        @Override
        public void writeId(@NotNull PlainEntityForExternalIdTest entity, long id) {
            throw new UnsupportedOperationException(
                    "not exercised: getByExternalId() fails before any SQL");
        }

        @Override
        public @NotNull PlainEntityForExternalIdTest fromRow(@NotNull ResultSet row) {
            throw new UnsupportedOperationException(
                    "not exercised: getByExternalId() fails before any SQL");
        }

        @Override
        public @Nullable Long versionValue(@NotNull PlainEntityForExternalIdTest entity) {
            throw new UnsupportedOperationException(
                    "not exercised: getByExternalId() fails before any SQL");
        }

        @Override
        public void writeVersion(@NotNull PlainEntityForExternalIdTest entity, long version) {
            throw new UnsupportedOperationException(
                    "not exercised: getByExternalId() fails before any SQL");
        }
    }
}

package org.kekrop.database.core.crud;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.SortDirection;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-WHERE-22, DATABASE-CORE-WHERE-2, DATABASE-CORE-WHERE-4, DATABASE-QUERY-26,
// DATABASE-QUERY-25, DATABASE-TYPE-24.
/**
 * A {@link ColumnType#BYTES} attribute has no meaningful order and no use as a filter operand, so the way
 * {@code JSONB} is refused applies: a sort over it is refused in the {@code sortedBy} call itself and every
 * condition leaf over it while the condition is resolved, at the {@code where(...)} call, each with a
 * {@link KekropDatabaseException} naming the entity class and the field, and before any SQL (no connection
 * is borrowed). The refusal precedes the value type check, so a {@code byte[]} operand does not make a
 * {@code BYTES} leaf valid.
 */
@DisplayName("BYTES attribute refusals at the query call")
class BytesQueryRefusalTest {

    private static final class BlobProbeEntity implements KekropEntity {
        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    private static final class BlobProbeAccess implements EntityAccess<BlobProbeEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull BlobProbeEntity entity, @NotNull String attributeName) {
            throw new UnsupportedOperationException("not exercised: the refusals precede any read");
        }

        @Override
        public void writeId(@NotNull BlobProbeEntity entity, long id) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @NotNull BlobProbeEntity fromRow(@NotNull ResultSet row) throws SQLException {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public @Nullable Long versionValue(@NotNull BlobProbeEntity entity) {
            throw new UnsupportedOperationException("not exercised");
        }

        @Override
        public void writeVersion(@NotNull BlobProbeEntity entity, long version) {
            throw new UnsupportedOperationException("not exercised");
        }
    }

    private static final TableMeta META =
            new TableMeta(
                    "blob_probe",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 255, -1, -1, false, null),
                            new AttributeMeta(
                                    "payload", ColumnType.BYTES, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(BlobProbeEntity.class, META);
        EntityRegistry.registerAccess(BlobProbeEntity.class, new BlobProbeAccess());
        EntityRegistry.registerFieldNames(
                BlobProbeEntity.class, Map.of("label", "label", "payload", "payload"));
    }

    private static @NotNull ResolvedWhere resolve(@NotNull KekropCondition condition) {
        return WhereResolver.resolve(BlobProbeEntity.class, condition);
    }

    private static @NotNull TableController<BlobProbeEntity> controller(@NotNull Script script) {
        return new TableController<>(
                BlobProbeEntity.class,
                new CrudExecutor(
                        new TestDialect(),
                        new TransactionContext(FakeConnection.dataSource(script)),
                        ""));
    }

    // --- DATABASE-QUERY-26

    @Test
    @DisplayName("sortedBy over a BYTES attribute is refused at the sortedBy call before any SQL")
    void sortedByIsRefusedAtTheCallBeforeAnySql() {
        Script script = new Script();
        TableController<BlobProbeEntity> controller = controller(script);

        assertThatThrownBy(() -> controller.sortedBy("payload"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BlobProbeEntity.class.getName())
                .hasMessageContaining("payload");

        assertThat(script.connectionsIssued).as("no connection may be borrowed").isZero();
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("a BYTES attribute is refused as a chained second sort key with a direction too")
    void aChainedSortWithADirectionIsRefused() {
        Script script = new Script();
        TableController<BlobProbeEntity> controller = controller(script);

        assertThatThrownBy(
                        () -> controller.sortedBy("label").sortedBy("payload", SortDirection.DESC))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("payload");

        assertThat(script.connectionsIssued).isZero();
    }

    @Test
    @DisplayName("sortedBy over a text attribute of the same entity still works")
    void sortedByOverAnotherAttributeStillWorks() {
        TableController<BlobProbeEntity> controller = controller(new Script());

        assertThat(controller.sortedBy("label")).isNotNull();
    }

    // --- DATABASE-CORE-WHERE-22

    @Test
    @DisplayName("every comparison, in, null-check and text leaf over a BYTES attribute is refused")
    void everyLeafOverABytesAttributeIsRefused() {
        // Typed Object[] so in(...) receives the array as its varargs array, one byte[] per
        // element.
        Object[] byteArrayValues = {new byte[] {1}, new byte[] {2}};
        List<KekropCondition> conditions =
                List.of(
                        KekropCondition.field("payload").eq(new byte[] {1}),
                        KekropCondition.field("payload").notEq(new byte[] {1}),
                        KekropCondition.field("payload").lt(new byte[] {1}),
                        KekropCondition.field("payload").lte(new byte[] {1}),
                        KekropCondition.field("payload").gt(new byte[] {1}),
                        KekropCondition.field("payload").gte(new byte[] {1}),
                        KekropCondition.field("payload").in(byteArrayValues),
                        KekropCondition.field("payload").isNull(),
                        KekropCondition.field("payload").isNotNull(),
                        KekropCondition.field("payload").like("%a%"),
                        KekropCondition.field("payload").likeIgnoreCase("%a%"));

        for (KekropCondition condition : conditions) {
            assertThatThrownBy(() -> resolve(condition))
                    .as(condition.toString())
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining(BlobProbeEntity.class.getName())
                    .hasMessageContaining("payload");
        }
    }

    @Test
    @DisplayName("a value that is not a byte[] does not change the refusal of a BYTES leaf")
    void aWrongOperandTypeIsStillTheBytesRefusal() {
        assertThatThrownBy(() -> resolve(KekropCondition.field("payload").eq("text")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("payload")
                .hasMessageContaining("BYTES");
    }

    @Test
    @DisplayName("a BYTES leaf anywhere in a nested tree fails the whole resolve")
    void aBytesLeafInANestedTreeFailsTheWholeResolve() {
        KekropCondition tree =
                KekropCondition.and(
                        KekropCondition.field("label").eq("a"),
                        KekropCondition.not(
                                KekropCondition.or(
                                        KekropCondition.field("label").eq("b"),
                                        KekropCondition.field("payload").isNull())));

        assertThatThrownBy(() -> resolve(tree))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("payload");
    }

    @Test
    @DisplayName(
            "where(...) refuses a BYTES leaf at the where call, never at fetch or count, before any SQL")
    void whereIsRefusedAtTheWhereCallBeforeAnySql() {
        Script script = new Script();
        TableController<BlobProbeEntity> controller = controller(script);

        assertThatThrownBy(() -> controller.where(KekropCondition.field("payload").isNull()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BlobProbeEntity.class.getName())
                .hasMessageContaining("payload");

        assertThat(script.connectionsIssued).as("no connection may be borrowed").isZero();
        assertThat(script.executedSql).isEmpty();
    }

    @Test
    @DisplayName("a condition over the text attribute of the same entity still resolves")
    void aConditionOverAnotherAttributeStillResolves() {
        ResolvedWhere resolved = resolve(KekropCondition.field("label").eq("a"));

        assertThat(resolved.values()).containsExactly("a");
    }
}

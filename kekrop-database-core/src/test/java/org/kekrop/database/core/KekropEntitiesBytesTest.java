package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-HOOKS-9, DATABASE-TYPE-21, DATABASE-TYPE-23.
/**
 * Contract oracle for {@link KekropEntities#changedAttributes} over a {@link ColumnType#BYTES} attribute:
 * the comparison is by content ({@link java.util.Arrays#equals(byte[], byte[])} semantics), so an in-place
 * change of the entity's array against a snapshot copy is reported and a new array of equal content is
 * not; {@code null} and an empty array are distinct values. Real objects throughout.
 */
@DisplayName("KekropEntities.changedAttributes() over a BYTES attribute")
class KekropEntitiesBytesTest {

    private static final class BlobEntity implements KekropEntity {
        private final @Nullable Long id;
        private final @Nullable String label;
        private final byte @Nullable [] data;

        BlobEntity(@Nullable Long id, @Nullable String label, byte @Nullable [] data) {
            this.id = id;
            this.label = label;
            this.data = data;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    private static final class BlobAccess implements EntityAccess<BlobEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull BlobEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "label" -> entity.label;
                case "data" -> entity.data;
                default ->
                        throw new IllegalArgumentException("Unknown attribute: " + attributeName);
            };
        }

        @Override
        public void writeId(@NotNull BlobEntity entity, long id) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull BlobEntity fromRow(@NotNull ResultSet row) throws SQLException {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @Nullable Long versionValue(@NotNull BlobEntity entity) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public void writeVersion(@NotNull BlobEntity entity, long version) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }
    }

    private static final TableMeta META =
            new TableMeta(
                    "blob_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("label", ColumnType.STRING, 255, -1, -1, false, null),
                            new AttributeMeta("data", ColumnType.BYTES, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(BlobEntity.class, META);
        EntityRegistry.registerAccess(BlobEntity.class, new BlobAccess());
    }

    @Test
    @DisplayName("an in-place change of the entity's array against a snapshot copy is reported")
    void anInPlaceChangeAgainstASnapshotCopyIsReported() {
        byte[] array = {1, 2, 3, 4};
        BlobEntity snapshot = new BlobEntity(5L, "x", array.clone());
        BlobEntity entity = new BlobEntity(5L, "x", array);

        array[2] = 99;

        assertThat(KekropEntities.changedAttributes(snapshot, entity)).containsExactly("data");
    }

    @Test
    @DisplayName("a new array of equal content is not reported")
    void aNewArrayOfEqualContentIsNotReported() {
        BlobEntity snapshot = new BlobEntity(5L, "x", new byte[] {1, 2, 3, 4});
        BlobEntity entity = new BlobEntity(5L, "x", new byte[] {1, 2, 3, 4});

        assertThat(KekropEntities.changedAttributes(snapshot, entity)).isEmpty();
    }

    @Test
    @DisplayName("the very same array instance on both sides is not reported")
    void theSameArrayInstanceIsNotReported() {
        byte[] array = {1, 2, 3};

        assertThat(
                        KekropEntities.changedAttributes(
                                new BlobEntity(5L, "x", array), new BlobEntity(5L, "x", array)))
                .isEmpty();
    }

    @Test
    @DisplayName("an array of the same length with one different byte is reported")
    void aDifferentByteIsReported() {
        BlobEntity snapshot = new BlobEntity(5L, "x", new byte[] {1, 2, 3});
        BlobEntity entity = new BlobEntity(5L, "x", new byte[] {1, 2, 4});

        assertThat(KekropEntities.changedAttributes(snapshot, entity)).containsExactly("data");
    }

    @Test
    @DisplayName("an array that is a prefix of the other is reported")
    void aDifferentLengthIsReported() {
        BlobEntity snapshot = new BlobEntity(5L, "x", new byte[] {1, 2, 3});
        BlobEntity entity = new BlobEntity(5L, "x", new byte[] {1, 2});

        assertThat(KekropEntities.changedAttributes(snapshot, entity)).containsExactly("data");
    }

    @Test
    @DisplayName("null to an array and an array to null are each reported, null to null is not")
    void nullTransitionsAreReported() {
        BlobEntity absent = new BlobEntity(5L, "x", null);
        BlobEntity present = new BlobEntity(5L, "x", new byte[] {1});

        assertThat(KekropEntities.changedAttributes(absent, present)).containsExactly("data");
        assertThat(KekropEntities.changedAttributes(present, absent)).containsExactly("data");
        assertThat(KekropEntities.changedAttributes(absent, new BlobEntity(5L, "x", null)))
                .isEmpty();
    }

    @Test
    @DisplayName("null and an empty array are distinct values, two empty arrays are equal")
    void nullAndEmptyAreDistinct() {
        BlobEntity absent = new BlobEntity(5L, "x", null);
        BlobEntity empty = new BlobEntity(5L, "x", new byte[0]);

        assertThat(KekropEntities.changedAttributes(absent, empty)).containsExactly("data");
        assertThat(KekropEntities.changedAttributes(empty, absent)).containsExactly("data");
        assertThat(KekropEntities.changedAttributes(empty, new BlobEntity(5L, "x", new byte[0])))
                .isEmpty();
    }

    @Test
    @DisplayName(
            "a changed array and a changed other attribute are reported together, in attribute order")
    void aChangedArrayAndAChangedOtherAttributeAreBothReported() {
        BlobEntity snapshot = new BlobEntity(5L, "x", new byte[] {1});
        BlobEntity entity = new BlobEntity(5L, "y", new byte[] {2});

        assertThat(KekropEntities.changedAttributes(snapshot, entity))
                .containsExactly("label", "data");
    }
}

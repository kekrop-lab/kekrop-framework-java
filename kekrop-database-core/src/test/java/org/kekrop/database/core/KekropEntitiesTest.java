package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * Bucket-A contract oracle for {@link KekropEntities#changedAttributes}, the scope revision
 * landed under ({@code DATABASE-CORE-HOOKS-9}): both-non-null and
 * same-concrete-class fail-fasts, {@link java.util.Objects#equals} comparison per attribute (including a
 * null-to-value change), and an unmodifiable result. Real objects throughout — no Mockito, this is not an
 * infrastructure boundary.
 */
@DisplayName("KekropEntities.changedAttributes() contract")
class KekropEntitiesTest {

    private static final class DiffEntity implements KekropEntity {
        private final @Nullable Long id;
        private final @Nullable String name;
        private final @Nullable Boolean active;

        DiffEntity(@Nullable Long id, @Nullable String name, @Nullable Boolean active) {
            this.id = id;
            this.name = name;
            this.active = active;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }

        @Nullable
        String name() {
            return name;
        }

        @Nullable
        Boolean active() {
            return active;
        }
    }

    /** A distinct {@link KekropEntity} implementation, only ever used to trigger the different-class
     * fail-fast — never registered, since that check runs before any registry lookup. */
    private static final class OtherEntity implements KekropEntity {
        @Override
        public @Nullable Long id() {
            return null;
        }
    }

    private static final class DiffAccess implements EntityAccess<DiffEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull DiffEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "name" -> entity.name();
                case "active" -> entity.active();
                default ->
                        throw new IllegalArgumentException("Unknown attribute: " + attributeName);
            };
        }

        @Override
        public void writeId(@NotNull DiffEntity entity, long id) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull DiffEntity fromRow(@NotNull ResultSet row) throws SQLException {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @Nullable Long versionValue(@NotNull DiffEntity entity) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public void writeVersion(@NotNull DiffEntity entity, long version) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }
    }

    private static final TableMeta META =
            new TableMeta(
                    "diff_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null),
                            new AttributeMeta("active", ColumnType.BOOL, -1, -1, -1, false, null)),
                    List.of());

    /**
     * A second fixture whose {@link TableMeta#attributes()} carries the implicit, framework-owned
     * {@code "version"} column alongside one ordinary attribute — probing that {@link
     * KekropEntities#changedAttributes} excludes it even though its value genuinely differs between
     * {@code old} and {@code current}, the exact regression it guards.
     */
    private static final class VersionedDiffEntity implements KekropEntity {
        private final @Nullable Long id;
        private final @Nullable String name;
        private final @Nullable Long version;

        VersionedDiffEntity(@Nullable Long id, @Nullable String name, @Nullable Long version) {
            this.id = id;
            this.name = name;
            this.version = version;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }

        @Nullable
        String name() {
            return name;
        }

        @Nullable
        Long version() {
            return version;
        }
    }

    private static final class VersionedDiffAccess implements EntityAccess<VersionedDiffEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull VersionedDiffEntity entity, @NotNull String attributeName) {
            return switch (attributeName) {
                case "name" -> entity.name();
                case "version" -> entity.version();
                default ->
                        throw new IllegalArgumentException("Unknown attribute: " + attributeName);
            };
        }

        @Override
        public void writeId(@NotNull VersionedDiffEntity entity, long id) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull VersionedDiffEntity fromRow(@NotNull ResultSet row) throws SQLException {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @Nullable Long versionValue(@NotNull VersionedDiffEntity entity) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public void writeVersion(@NotNull VersionedDiffEntity entity, long version) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }
    }

    private static final TableMeta VERSIONED_META =
            new TableMeta(
                    "versioned_diff_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null),
                            new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(DiffEntity.class, META);
        EntityRegistry.registerAccess(DiffEntity.class, new DiffAccess());
        EntityRegistry.register(VersionedDiffEntity.class, VERSIONED_META);
        EntityRegistry.registerAccess(VersionedDiffEntity.class, new VersionedDiffAccess());
    }

    @Test
    @DisplayName("no differing attribute values -> an empty set")
    void noDifferencesReturnsEmptySet() {
        DiffEntity old = new DiffEntity(1L, "Ada", true);
        DiffEntity current = new DiffEntity(1L, "Ada", true);

        assertThat(KekropEntities.changedAttributes(old, current)).isEmpty();
    }

    @Test
    @DisplayName("a differing attribute value is reported by name")
    void differingValueIsReported() {
        DiffEntity old = new DiffEntity(1L, "Ada", true);
        DiffEntity current = new DiffEntity(1L, "Grace", true);

        assertThat(KekropEntities.changedAttributes(old, current)).containsExactly("name");
    }

    @Test
    @DisplayName(
            "every attribute whose value differs is reported, comparing via Objects.equals "
                    + "(a null-to-value change counts as a difference)")
    void multipleDifferencesAreAllReported() {
        DiffEntity old = new DiffEntity(1L, "Ada", null);
        DiffEntity current = new DiffEntity(1L, "Grace", true);

        assertThat(KekropEntities.changedAttributes(old, current))
                .containsExactlyInAnyOrder("name", "active");
    }

    @Test
    @DisplayName("the returned set is unmodifiable")
    @SuppressWarnings("DataFlowIssue") // intentional mutation of an unmodifiable set, asserting the
    // UnsupportedOperationException contract — the probe IS the point of this test
    // (INFRA-SUPPRESS-9)
    void returnedSetIsUnmodifiable() {
        DiffEntity old = new DiffEntity(1L, "Ada", true);
        DiffEntity current = new DiffEntity(1L, "Grace", true);

        Set<String> changed = KekropEntities.changedAttributes(old, current);

        assertThatThrownBy(() -> changed.add("intruder"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("a null old argument fails fast")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void nullOldFailsFast() {
        DiffEntity current = new DiffEntity(1L, "Ada", true);

        assertThatThrownBy(() -> KekropEntities.changedAttributes(null, current))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("old");
    }

    @Test
    @DisplayName("a null current argument fails fast")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void nullCurrentFailsFast() {
        DiffEntity old = new DiffEntity(1L, "Ada", true);

        assertThatThrownBy(() -> KekropEntities.changedAttributes(old, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("current");
    }

    @Test
    @DisplayName(
            "the implicit \"version\" column is never reported, even when its value genuinely "
                    + "differs between old and current")
    void versionAttributeIsExcludedEvenWhenItDiffers() {
        VersionedDiffEntity old = new VersionedDiffEntity(1L, "Ada", 3L);
        VersionedDiffEntity current = new VersionedDiffEntity(1L, "Ada", 4L);

        assertThat(KekropEntities.changedAttributes(old, current)).isEmpty();
    }

    @Test
    @DisplayName(
            "an ordinary attribute change is still reported on a versioned entity, alongside the "
                    + "excluded \"version\" column")
    void ordinaryAttributeChangeIsStillReportedOnAVersionedEntity() {
        VersionedDiffEntity old = new VersionedDiffEntity(1L, "Ada", 3L);
        VersionedDiffEntity current = new VersionedDiffEntity(1L, "Grace", 4L);

        assertThat(KekropEntities.changedAttributes(old, current)).containsExactly("name");
    }

    @Test
    @DisplayName("differing concrete classes fail fast, naming both classes")
    void differingClassesFailFast() {
        DiffEntity old = new DiffEntity(1L, "Ada", true);
        OtherEntity current = new OtherEntity();

        assertThatThrownBy(() -> KekropEntities.changedAttributes(old, current))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DiffEntity.class.getName())
                .hasMessageContaining(OtherEntity.class.getName());
    }
}

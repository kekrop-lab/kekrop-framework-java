package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * Companion to {@link KekropEntitiesTest}: two edge cases the
 * existing oracle does not pin — a value-to-{@code null} transition (only the {@code null}-to-value
 * direction is covered there) and an attribute whose logical name ({@link AttributeMeta#name()}) differs
 * from the Java field it is backed, exercising that {@link KekropEntities#changedAttributes} reports by
 * logical name, never by field name. Real objects throughout — no Mockito.
 */
@DisplayName("KekropEntities.changedAttributes() edge cases")
class KekropEntitiesEdgeCaseTest {

    /** The Java field is {@code displayName}; the logical/column attribute name is deliberately different
     * ({@code "full_name"}) — the shape {@link EntityAccess} is built to bridge. */
    private static final class RenamedFieldEntity implements KekropEntity {
        private final @Nullable Long id;
        private final @Nullable String displayName;

        RenamedFieldEntity(@Nullable Long id, @Nullable String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        @Override
        public @Nullable Long id() {
            return id;
        }

        @Nullable
        String displayName() {
            return displayName;
        }
    }

    private static final class RenamedFieldAccess implements EntityAccess<RenamedFieldEntity> {
        @Override
        public @Nullable Object attributeValue(
                @NotNull RenamedFieldEntity entity, @NotNull String attributeName) {
            if (attributeName.equals("full_name")) {
                return entity.displayName();
            }
            throw new IllegalArgumentException("Unknown attribute: " + attributeName);
        }

        @Override
        public void writeId(@NotNull RenamedFieldEntity entity, long id) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @NotNull RenamedFieldEntity fromRow(@NotNull ResultSet row) throws SQLException {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public @Nullable Long versionValue(@NotNull RenamedFieldEntity entity) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }

        @Override
        public void writeVersion(@NotNull RenamedFieldEntity entity, long version) {
            throw new UnsupportedOperationException("not exercised by these tests");
        }
    }

    private static final TableMeta META =
            new TableMeta(
                    "renamed_field_entity",
                    SchemaMode.MANAGED,
                    List.of(
                            new AttributeMeta(
                                    "full_name", ColumnType.STRING, 255, -1, -1, false, null)),
                    List.of());

    @BeforeAll
    static void registerEntity() {
        EntityRegistry.register(RenamedFieldEntity.class, META);
        EntityRegistry.registerAccess(RenamedFieldEntity.class, new RenamedFieldAccess());
    }

    @Test
    @DisplayName("a value-to-null transition is reported, same as the null-to-value direction")
    void valueToNullTransitionIsReported() {
        RenamedFieldEntity old = new RenamedFieldEntity(1L, "Ada");
        RenamedFieldEntity current = new RenamedFieldEntity(1L, null);

        assertThat(KekropEntities.changedAttributes(old, current)).containsExactly("full_name");
    }

    @Test
    @DisplayName(
            "a differing attribute is reported by its logical/column name, never by the Java field "
                    + "name backing it")
    void differingAttributeIsReportedByLogicalNameNotFieldName() {
        RenamedFieldEntity old = new RenamedFieldEntity(1L, "Ada");
        RenamedFieldEntity current = new RenamedFieldEntity(1L, "Grace");

        Set<String> changed = KekropEntities.changedAttributes(old, current);

        assertThat(changed).containsExactly("full_name").doesNotContain("displayName");
    }

    @Test
    @DisplayName("no differing values on a renamed-field entity reports an empty set")
    void noDifferenceOnRenamedFieldEntityReportsEmptySet() {
        RenamedFieldEntity old = new RenamedFieldEntity(1L, "Ada");
        RenamedFieldEntity current = new RenamedFieldEntity(1L, "Ada");

        assertThat(KekropEntities.changedAttributes(old, current)).isEmpty();
    }
}

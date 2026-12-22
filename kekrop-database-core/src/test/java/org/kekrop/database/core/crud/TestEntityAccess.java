package org.kekrop.database.core.crud;

import java.sql.ResultSet;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;

/**
 * A hand-written {@link EntityAccess} for {@link TestEntity} — standing in for a
 * handler-generated implementation (a later slice). Attribute access is a plain {@code switch} on the
 * logical attribute name, matching {@link TestEntity}'s own field accessors.
 */
final class TestEntityAccess implements EntityAccess<TestEntity> {

    @Override
    public @Nullable Object attributeValue(
            @NotNull TestEntity entity, @NotNull String attributeName) {
        return switch (attributeName) {
            case "name" -> entity.name();
            case "active" -> entity.active();
            default -> throw new IllegalArgumentException("Unknown attribute: " + attributeName);
        };
    }

    @Override
    public void writeId(@NotNull TestEntity entity, long id) {
        entity.setId(id);
    }

    @Override
    public @NotNull TestEntity fromRow(@NotNull ResultSet row) throws SQLException {
        Long id = (Long) row.getObject("id");
        String name = (String) row.getObject("name");
        Boolean active = (Boolean) row.getObject("active");
        return new TestEntity(id, name, active);
    }

    // TestEntity's own TableMeta carries no "version" attribute (own CrudExecutor gate skips the
    // whole optimistic-lock path unless the table declares one) — never exercised by
    // CrudExecutorTest.
    @Override
    public @Nullable Long versionValue(@NotNull TestEntity entity) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeVersion(@NotNull TestEntity entity, long version) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }
}

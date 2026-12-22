package org.kekrop.database.core.crud;

import java.sql.ResultSet;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;

/**
 * A hand-written {@link EntityAccess} for {@link VersionedEntity} — standing in for a
 * handler-generated implementation. Unlike every other {@code EntityAccess} fixture in this package,
 * {@link #versionValue}/{@link #writeVersion} are REAL implementations, not throwing stubs: {@link
 * CrudExecutorVersionTest} exercises {@code CrudExecutor}'s optimistic-locking write path through them
 * directly.
 */
final class VersionedEntityAccess implements EntityAccess<VersionedEntity> {

    @Override
    public @Nullable Object attributeValue(
            @NotNull VersionedEntity entity, @NotNull String attributeName) {
        return switch (attributeName) {
            case "name" -> entity.name();
            // A real handler-generated entity answers "version" here too (own implicit
            // kekropAttributeValue arm) — CrudExecutor's write path never actually reaches this
            // branch
            // for "version" (bindSlots always substitutes its own versionOverride for that one
            // name);
            // kept only for fidelity to the generated shape.
            case "version" -> entity.version();
            default -> throw new IllegalArgumentException("Unknown attribute: " + attributeName);
        };
    }

    @Override
    public void writeId(@NotNull VersionedEntity entity, long id) {
        entity.setId(id);
    }

    @Override
    public @NotNull VersionedEntity fromRow(@NotNull ResultSet row) throws SQLException {
        Long id = (Long) row.getObject("id");
        String name = (String) row.getObject("name");
        Long version = (Long) row.getObject("version");
        return new VersionedEntity(id, name, version);
    }

    @Override
    public @Nullable Long versionValue(@NotNull VersionedEntity entity) {
        return entity.version();
    }

    @Override
    public void writeVersion(@NotNull VersionedEntity entity, long version) {
        entity.setVersion(version);
    }
}

package org.kekrop.database.core.crud;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;

/**
 * A hand-written {@link EntityAccess} for {@link TimestampedEntity} — standing in for a
 * handler-generated implementation. Unlike every other {@code EntityAccess} fixture in this package,
 * {@link #writeCreatedAt}/{@link #writeUpdatedAt} are REAL overrides, not the inherited no-op default:
 * {@link CrudExecutorTimestampTest} exercises {@code CrudExecutor}'s write-path stamping through
 * them directly.
 *
 * <p><b>{@link #attributeValue} answers {@code "created_at"} too, deliberately.</b> {@code
 * CrudExecutor.update} never supplies a {@code createdAtOverride} (created_at is never rewritten at
 * UPDATE) — when the dialect's UPDATE SET clause includes that column anyway (an ordinary {@code
 * TableMeta.attributes} entry, like any other), {@code bindSlots} falls through to this method,
 * round-tripping the entity's own already-known value unchanged. This is what makes "never rewritten"
 * observable at this level, without any {@code Dialect} change.
 */
final class TimestampedEntityAccess implements EntityAccess<TimestampedEntity> {

    @Override
    public @Nullable Object attributeValue(
            @NotNull TimestampedEntity entity, @NotNull String attributeName) {
        return switch (attributeName) {
            case "name" -> entity.name();
            case "created_at" -> entity.createdAt();
            case "updated_at" -> entity.updatedAt();
            default -> throw new IllegalArgumentException("Unknown attribute: " + attributeName);
        };
    }

    @Override
    public void writeId(@NotNull TimestampedEntity entity, long id) {
        entity.setId(id);
    }

    // TimestampedEntity's own TableMeta carries no "version" attribute — never exercised by
    // CrudExecutorTimestampTest (same precedent as TestEntityAccess's own throwing stubs).
    @Override
    public @Nullable Long versionValue(@NotNull TimestampedEntity entity) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeVersion(@NotNull TimestampedEntity entity, long version) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeCreatedAt(@NotNull TimestampedEntity entity, @NotNull Instant createdAt) {
        entity.setCreatedAt(createdAt);
    }

    @Override
    public void writeUpdatedAt(@NotNull TimestampedEntity entity, @NotNull Instant updatedAt) {
        entity.setUpdatedAt(updatedAt);
    }

    @Override
    public @NotNull TimestampedEntity fromRow(@NotNull ResultSet row) throws SQLException {
        Long id = (Long) row.getObject("id");
        String name = (String) row.getObject("name");
        Instant createdAt = (Instant) row.getObject("created_at");
        Instant updatedAt = (Instant) row.getObject("updated_at");
        return new TimestampedEntity(id, name, createdAt, updatedAt);
    }
}

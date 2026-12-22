package org.kekrop.database.core.crud;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;

/**
 * A hand-written {@link EntityAccess} for {@link UserOwnedTimestampNamedEntity}.
 * {@link #writeCreatedAt}/{@link #writeUpdatedAt} deliberately throw rather than
 * silently accepting a call: {@code CrudExecutor} must never invoke either one for this entity — its
 * {@code TableMeta} carries no {@code createdAtColumn}/{@code updatedAtColumn} marker, so a call here
 * would itself be the regression this fixture exists to catch.
 */
final class UserOwnedTimestampNamedEntityAccess
        implements EntityAccess<UserOwnedTimestampNamedEntity> {

    @Override
    public @Nullable Object attributeValue(
            @NotNull UserOwnedTimestampNamedEntity entity, @NotNull String attributeName) {
        return switch (attributeName) {
            case "created_at" -> entity.createdAtField();
            case "updated_at" -> entity.updatedAtField();
            default -> throw new IllegalArgumentException("Unknown attribute: " + attributeName);
        };
    }

    @Override
    public void writeId(@NotNull UserOwnedTimestampNamedEntity entity, long id) {
        entity.setId(id);
    }

    // This entity's own TableMeta carries no "version" attribute — never exercised by
    // CrudExecutorTimestampTest (same precedent as TimestampedEntityAccess's own throwing stubs).
    @Override
    public @Nullable Long versionValue(@NotNull UserOwnedTimestampNamedEntity entity) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeVersion(@NotNull UserOwnedTimestampNamedEntity entity, long version) {
        throw new UnsupportedOperationException("not exercised: this table has no version column");
    }

    @Override
    public void writeCreatedAt(
            @NotNull UserOwnedTimestampNamedEntity entity, @NotNull Instant createdAt) {
        throw new UnsupportedOperationException(
                "must never be called: this entity's TableMeta carries no createdAtColumn marker");
    }

    @Override
    public void writeUpdatedAt(
            @NotNull UserOwnedTimestampNamedEntity entity, @NotNull Instant updatedAt) {
        throw new UnsupportedOperationException(
                "must never be called: this entity's TableMeta carries no updatedAtColumn marker");
    }

    @Override
    public @NotNull UserOwnedTimestampNamedEntity fromRow(@NotNull ResultSet row)
            throws SQLException {
        Long id = (Long) row.getObject("id");
        Instant createdAt = (Instant) row.getObject("created_at");
        Instant updatedAt = (Instant) row.getObject("updated_at");
        return new UserOwnedTimestampNamedEntity(id, createdAt, updatedAt);
    }
}

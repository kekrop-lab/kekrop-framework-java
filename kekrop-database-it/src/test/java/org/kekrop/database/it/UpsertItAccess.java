package org.kekrop.database.it;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.JdbcValues;

/**
 * The {@link EntityAccess} a handler would generate for {@link UpsertItEntity}, written by hand. {@code
 * hooked} selects between the two subclasses: a plain access leaves the hook methods at their no-op
 * defaults and reports no hook, which is what unlocks the single-statement upsert shape; a hooked one
 * forwards to {@link UpsertItEntity.Hooked} and keeps a snapshot copy, like generated code.
 */
final class UpsertItAccess<E extends UpsertItEntity> implements EntityAccess<E> {

    private final @NotNull Supplier<E> factory;
    private final boolean hooked;

    UpsertItAccess(@NotNull Supplier<E> factory, boolean hooked) {
        this.factory = factory;
        this.hooked = hooked;
    }

    @Override
    public @Nullable Object attributeValue(@NotNull E entity, @NotNull String attributeName) {
        return switch (attributeName) {
            case "version" -> entity.version();
            case "created_at" -> entity.createdAt();
            case "updated_at" -> entity.updatedAt();
            case "external_id" -> entity.externalId();
            case "code" -> entity.code();
            case "region" -> entity.region();
            case "label" -> entity.label();
            case "qty" -> entity.qty();
            case "slot" -> entity.slot();
            default ->
                    throw new IllegalStateException(
                            "UpsertItAccess has no attribute '" + attributeName + "'");
        };
    }

    @Override
    public void writeId(@NotNull E entity, long id) {
        entity.setId(id);
    }

    @Override
    public @Nullable Long versionValue(@NotNull E entity) {
        return entity.version();
    }

    @Override
    public void writeVersion(@NotNull E entity, long version) {
        entity.setVersion(version);
    }

    @Override
    public void writeCreatedAt(@NotNull E entity, @NotNull Instant createdAt) {
        entity.setCreatedAt(createdAt);
    }

    @Override
    public void writeUpdatedAt(@NotNull E entity, @NotNull Instant updatedAt) {
        entity.setUpdatedAt(updatedAt);
    }

    @Override
    public void writeExternalId(@NotNull E entity, @NotNull String externalId) {
        entity.setExternalId(externalId);
    }

    @Override
    public @NotNull E fromRow(@NotNull ResultSet row) throws SQLException {
        E entity = factory.get();
        entity.setId(row.getLong("id"));
        entity.setVersion(JdbcValues.longValue(row, "version"));
        entity.setCreatedAt(JdbcValues.instant(row, "created_at"));
        entity.setUpdatedAt(JdbcValues.instant(row, "updated_at"));
        entity.setExternalId(JdbcValues.string(row, "external_id"));
        entity.setCode(JdbcValues.string(row, "code"));
        entity.setRegion(JdbcValues.string(row, "region"));
        entity.setLabel(JdbcValues.string(row, "label"));
        entity.setQty(JdbcValues.integer(row, "qty"));
        entity.setSlot(JdbcValues.integer(row, "slot"));
        return entity;
    }

    @Override
    public boolean declaresBeforeInsert() {
        return hooked;
    }

    @Override
    public boolean declaresBeforeUpdate() {
        return hooked;
    }

    @Override
    public void beforeInsert(@NotNull E entity) {
        if (entity instanceof UpsertItEntity.Hooked h) {
            h.beforeInsert();
        }
    }

    @Override
    public void beforeUpdate(@NotNull E entity, @Nullable E snapshot) {
        if (entity instanceof UpsertItEntity.Hooked h) {
            h.beforeUpdate(snapshot);
        }
    }

    @Override
    public @Nullable E snapshot(@NotNull E entity) {
        if (!hooked) {
            return null;
        }
        @SuppressWarnings("unchecked")
        E copy = (E) entity.snapshot();
        return copy;
    }

    @Override
    public void refreshSnapshot(@NotNull E entity) {
        if (!hooked) {
            return;
        }
        E copy = factory.get();
        Long id = entity.id();
        if (id != null) {
            copy.setId(id);
        }
        copy.setVersion(entity.version());
        copy.setCreatedAt(entity.createdAt());
        copy.setUpdatedAt(entity.updatedAt());
        copy.setExternalId(entity.externalId());
        copy.setCode(entity.code());
        copy.setRegion(entity.region());
        copy.setLabel(entity.label());
        copy.setQty(entity.qty());
        copy.setSlot(entity.slot());
        entity.setSnapshot(copy);
    }
}

package org.kekrop.database.it;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.JdbcValues;

/**
 * The {@link EntityAccess} a handler would generate for {@link DeleteItEntity}, written by hand. A plain
 * access reports no {@code @BeforeDelete} hook, which unlocks the one-statement delete; a hooked one
 * forwards to {@link DeleteItEntity.Hooked}. {@link #materialized} counts {@code fromRow} calls, so a test
 * can prove that the one-statement delete reads and materializes no row.
 */
final class DeleteItAccess<E extends DeleteItEntity> implements EntityAccess<E> {

    private final @NotNull Supplier<E> factory;
    private final boolean hooked;
    final @NotNull AtomicInteger materialized = new AtomicInteger();

    DeleteItAccess(@NotNull Supplier<E> factory, boolean hooked) {
        this.factory = factory;
        this.hooked = hooked;
    }

    @Override
    public @Nullable Object attributeValue(@NotNull E entity, @NotNull String attributeName) {
        return switch (attributeName) {
            case "version" -> entity.version();
            case "code" -> entity.code();
            case "expires_at" -> entity.expiresAt();
            default ->
                    throw new IllegalStateException(
                            "DeleteItAccess has no attribute '" + attributeName + "'");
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
    public @NotNull E fromRow(@NotNull ResultSet row) throws SQLException {
        materialized.incrementAndGet();
        E entity = factory.get();
        entity.setId(row.getLong("id"));
        entity.setVersion(JdbcValues.longValue(row, "version"));
        entity.setCode(JdbcValues.string(row, "code"));
        entity.setExpiresAt(JdbcValues.instant(row, "expires_at"));
        return entity;
    }

    @Override
    public boolean declaresBeforeInsert() {
        return false;
    }

    @Override
    public boolean declaresBeforeUpdate() {
        return false;
    }

    @Override
    public boolean declaresBeforeDelete() {
        return hooked;
    }

    @Override
    public void beforeDelete(@NotNull E entity) {
        if (entity instanceof DeleteItEntity.Hooked h) {
            h.beforeDelete();
        }
    }
}

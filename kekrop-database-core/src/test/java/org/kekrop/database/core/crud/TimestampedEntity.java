package org.kekrop.database.core.crud;

import java.time.Instant;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * A hand-written {@link KekropEntity} carrying the implicit, framework-owned {@code created_at}/{@code
 * updated_at} columns — standing in for a handler-generated entity, dedicated to
 * {@link CrudExecutorTimestampTest} rather than added onto {@link TestEntity}: every OTHER fixture in
 * this package keeps a {@code TableMeta} with neither attribute, so {@code CrudExecutor}'s
 * timestamp-stamping behavior stays fully opt-in per table and every earlier assertion
 * is completely unaffected by it (see {@code CrudExecutor.hasCreatedAtColumn}/{@code
 * hasUpdatedAtColumn}) — same precedent as {@link VersionedEntity}'s own Javadoc for.
 */
final class TimestampedEntity implements KekropEntity {

    private @Nullable Long id;
    private final @Nullable String name;
    private @Nullable Instant createdAt;
    private @Nullable Instant updatedAt;

    TimestampedEntity(
            @Nullable Long id,
            @Nullable String name,
            @Nullable Instant createdAt,
            @Nullable Instant updatedAt) {
        this.id = id;
        this.name = name;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    @Override
    public @Nullable Long id() {
        return id;
    }

    @Nullable
    String name() {
        return name;
    }

    @Override
    public @Nullable Instant createdAt() {
        return createdAt;
    }

    @Override
    public @Nullable Instant updatedAt() {
        return updatedAt;
    }

    void setId(long id) {
        this.id = id;
    }

    void setCreatedAt(@Nullable Instant createdAt) {
        this.createdAt = createdAt;
    }

    void setUpdatedAt(@Nullable Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}

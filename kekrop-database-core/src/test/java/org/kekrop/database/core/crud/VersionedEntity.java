package org.kekrop.database.core.crud;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * A hand-written {@link KekropEntity} carrying the implicit, framework-owned {@code version} column
 * — standing in for a handler-generated entity, dedicated to {@link
 * CrudExecutorVersionTest} rather than added onto {@link TestEntity}: every OTHER fixture in this
 * package keeps a {@code TableMeta} with no {@code "version"} attribute at all, so {@code
 * CrudExecutor}'s optimistic-locking behavior stays fully opt-in per table and every earlier
 * assertion is completely unaffected by it (see {@code CrudExecutor.hasVersionColumn}).
 */
final class VersionedEntity implements KekropEntity {

    private @Nullable Long id;
    private final @Nullable String name;
    private @Nullable Long version;

    VersionedEntity(@Nullable Long id, @Nullable String name, @Nullable Long version) {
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

    void setId(long id) {
        this.id = id;
    }

    void setVersion(long version) {
        this.version = version;
    }
}

package org.kekrop.database.core.crud;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * A hand-written {@link KekropEntity} for {@link CrudExecutorEnumTest}: a plain mutable object
 * with an {@code id} and one nullable {@code status} {@code ColumnType.ENUM} attribute — standing in for
 * what the handler will generate once lands. {@code save}/{@code delete} are never invoked in
 * these tests beyond {@code save}'s insert branch — only {@link #id} and the plain field accessor
 * {@link EnumEntityAccess} reads/writes are used.
 */
final class EnumEntity implements KekropEntity {

    /** A small sample enum, standing in for a real consumer-declared one. */
    enum Status {
        ACTIVE,
        DELETED
    }

    private @Nullable Long id;
    private final @Nullable Status status;

    EnumEntity(@Nullable Long id, @Nullable Status status) {
        this.id = id;
        this.status = status;
    }

    @Override
    public @Nullable Long id() {
        return id;
    }

    @Nullable
    Status status() {
        return status;
    }

    void setId(long id) {
        this.id = id;
    }
}

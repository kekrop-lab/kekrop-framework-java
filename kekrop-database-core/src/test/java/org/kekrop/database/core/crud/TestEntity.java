package org.kekrop.database.core.crud;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * A hand-written {@link KekropEntity} for {@link CrudExecutorTest}: a plain mutable object
 * with an {@code id}, a {@code notNull} {@code name} attribute and a nullable {@code active} attribute —
 * standing in for what the handler (a later slice) would generate. {@code save}/{@code delete} are
 * never invoked in these tests (the default {@link KekropEntity} throw is never exercised); only {@link
 * #id} and the plain field accessors {@link TestEntityAccess} reads/writes are used.
 */
final class TestEntity implements KekropEntity {

    private @Nullable Long id;
    private final @Nullable String name;
    private final @Nullable Boolean active;

    TestEntity(@Nullable Long id, @Nullable String name, @Nullable Boolean active) {
        this.id = id;
        this.name = name;
        this.active = active;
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
    Boolean active() {
        return active;
    }

    void setId(long id) {
        this.id = id;
    }
}

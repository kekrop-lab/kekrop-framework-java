package org.kekrop.database.core.raw;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * A hand-written {@link KekropEntity} for {@link RawExecutorTest} — standing in for what
 * the handler (a later slice) would generate. {@code save}/{@code delete} are never invoked in
 * these tests; only {@link #id} and the plain field accessors {@link ProbeEntityAccess} reads are
 * used.
 */
final class ProbeEntity implements KekropEntity {

    private final @Nullable Long id;
    private final @Nullable String name;
    private final @Nullable Boolean active;

    ProbeEntity(@Nullable Long id, @Nullable String name, @Nullable Boolean active) {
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
}

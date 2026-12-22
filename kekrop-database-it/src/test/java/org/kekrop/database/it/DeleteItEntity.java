package org.kekrop.database.it;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * Hand-written stand-in for a handler-processed entity used by {@link DeleteIT}: the surrogate id, the
 * {@code version} column and two user attributes, {@code code} and a {@code TIMESTAMP} {@code expiresAt}
 * the condition filters on. The two concrete subclasses exist because {@code EntityRegistry} is keyed by
 * the exact class: {@link Plain} declares no {@code @BeforeDelete} hook, {@link Hooked} declares one and
 * records its calls.
 */
abstract class DeleteItEntity implements KekropEntity {

    private @Nullable Long id;
    private @Nullable Long version;
    private @Nullable String code;
    private @Nullable Instant expiresAt;

    @Override
    public @Nullable Long id() {
        return id;
    }

    void setId(long id) {
        this.id = id;
    }

    @Nullable
    Long version() {
        return version;
    }

    void setVersion(@Nullable Long version) {
        this.version = version;
    }

    @Nullable
    String code() {
        return code;
    }

    void setCode(@Nullable String code) {
        this.code = code;
    }

    @Nullable
    Instant expiresAt() {
        return expiresAt;
    }

    void setExpiresAt(@Nullable Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    /** An entity with no hook declared. */
    static final class Plain extends DeleteItEntity {}

    /** An entity declaring {@code @BeforeDelete}; its calls are recorded in the static members below. */
    static final class Hooked extends DeleteItEntity {

        /** The id of every entity the hook ran on, in call order; cleared by the test before each case. */
        static final @NotNull List<Long> HOOKED_IDS = new CopyOnWriteArrayList<>();

        /** How many times the hook ran; reset by the test before each case. */
        static final @NotNull AtomicInteger CALLS = new AtomicInteger();

        /** The 1-based call number on which the hook throws, or {@code -1} for never. */
        static volatile int failOnCall = -1;

        /** Called with the 1-based call number and the entity on every hook call, or {@code null}. */
        static volatile @Nullable BiConsumer<Integer, Hooked> probe;

        static void reset() {
            HOOKED_IDS.clear();
            CALLS.set(0);
            failOnCall = -1;
            probe = null;
        }

        void beforeDelete() {
            int call = CALLS.incrementAndGet();
            HOOKED_IDS.add(id());
            if (call == failOnCall) {
                throw new IllegalStateException(
                        "beforeDelete hook failed on purpose on call " + call);
            }
            BiConsumer<Integer, Hooked> current = probe;
            if (current != null) {
                current.accept(call, this);
            }
        }
    }
}

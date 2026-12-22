package org.kekrop.database.it;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * Hand-written stand-in for a handler-processed entity used by {@link UpsertIT}: the surrogate id, every
 * framework column ({@code version}, {@code created_at}, {@code updated_at}, {@code external_id}) and five
 * user attributes. The two concrete subclasses exist because {@code EntityRegistry} is keyed by the exact
 * class: {@link Plain} declares no hook, {@link Hooked} records its hook calls in {@link #EVENTS}.
 */
abstract class UpsertItEntity implements KekropEntity {

    /** Hook calls of every {@link Hooked} instance, in order; cleared by the test before each case. */
    static final @NotNull List<String> EVENTS = new CopyOnWriteArrayList<>();

    private @Nullable Long id;
    private @Nullable Long version;
    private @Nullable Instant createdAt;
    private @Nullable Instant updatedAt;
    private @Nullable String externalId;
    private @Nullable String code;
    private @Nullable String region;
    private @Nullable String label;
    private @Nullable Integer qty;
    private @Nullable Integer slot;
    private @Nullable UpsertItEntity snapshot;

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

    /** The version of a row read back from the database, where {@code NOT NULL} guarantees it is present. */
    long versionValue() {
        return Objects.requireNonNull(version, "version");
    }

    void setVersion(@Nullable Long version) {
        this.version = version;
    }

    @Override
    public @Nullable Instant createdAt() {
        return createdAt;
    }

    void setCreatedAt(@Nullable Instant createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public @Nullable Instant updatedAt() {
        return updatedAt;
    }

    void setUpdatedAt(@Nullable Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public @Nullable String externalId() {
        return externalId;
    }

    void setExternalId(@Nullable String externalId) {
        this.externalId = externalId;
    }

    @Nullable
    String code() {
        return code;
    }

    /** The code of a row read back from the database, where {@code NOT NULL} guarantees it is present. */
    @NotNull
    String codeValue() {
        return Objects.requireNonNull(code, "code");
    }

    void setCode(@Nullable String code) {
        this.code = code;
    }

    @Nullable
    String region() {
        return region;
    }

    void setRegion(@Nullable String region) {
        this.region = region;
    }

    @Nullable
    String label() {
        return label;
    }

    void setLabel(@Nullable String label) {
        this.label = label;
    }

    @Nullable
    Integer qty() {
        return qty;
    }

    /** The quantity of a row whose test set it, so it is present. */
    int qtyValue() {
        return Objects.requireNonNull(qty, "qty");
    }

    void setQty(@Nullable Integer qty) {
        this.qty = qty;
    }

    @Nullable
    Integer slot() {
        return slot;
    }

    void setSlot(@Nullable Integer slot) {
        this.slot = slot;
    }

    @Nullable
    UpsertItEntity snapshot() {
        return snapshot;
    }

    void setSnapshot(@Nullable UpsertItEntity snapshot) {
        this.snapshot = snapshot;
    }

    /** The label that makes a {@link Hooked} hook throw, to prove a failing hook stops the upsert. */
    static final @NotNull String BOOM = "boom";

    /** An entity with no hook declared. */
    static final class Plain extends UpsertItEntity {}

    /** An entity declaring {@code @BeforeInsert} and {@code @BeforeUpdate}, recorded in {@link #EVENTS}. */
    static final class Hooked extends UpsertItEntity {

        void beforeInsert() {
            EVENTS.add("insert:" + code());
            if (BOOM.equals(label())) {
                throw new IllegalStateException("beforeInsert hook failed on purpose");
            }
        }

        void beforeUpdate(@Nullable UpsertItEntity old) {
            EVENTS.add("update:" + (old == null ? "no-snapshot" : old.label()) + "->" + label());
            if (BOOM.equals(label())) {
                throw new IllegalStateException("beforeUpdate hook failed on purpose");
            }
        }
    }
}

package org.kekrop.it.sample;

import java.time.Instant;
import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeDelete;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.core.KekropEntities;

/**
 * The e2e slice's entity-lifecycle-hooks sample entity ({@code DATABASE-E2E-SANDBOX-9}): a real {@code @Table} entity declaring all three
 * lifecycle hooks, wired exactly as an end user would write one — the standing oracle for
 * against a real PostgreSQL.
 *
 * <p>{@code createdAt} is deliberately {@code @Attribute(notNull = true)} and is NEVER set by test/caller
 * code — it exists only to prove a {@code @BeforeInsert} hook can legitimately fill a {@code notNull}
 * attribute before the executor's own {@code notNull} pre-check runs (invocation-order
 * contract): without the hook actually running, {@code save} on a freshly constructed instance would
 * fail its {@code notNull} pre-check before any SQL is ever built. {@code updatedAt} is filled only by
 * {@code @BeforeUpdate}, and stays {@code null} until the first update.
 *
 * <p>{@link #insertHookRan}/{@link #deleteHookRan}/{@link #lastOldName}/
 * {@link #lastChangedAttributes} are backed by plain, unannotated instrumentation fields — invisible to
 * the framework (an unannotated field carries no column mapping, never persisted) — read back by the IT
 * suite to prove a hook actually ran, and with what argument.
 */
@Table
public class AuditedItem implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    @Attribute(type = ColumnType.TIMESTAMP, notNull = true)
    private Instant createdAt;

    @Attribute(type = ColumnType.TIMESTAMP)
    private Instant updatedAt;

    @SuppressWarnings("unused")
    private boolean insertHookRan;
    @SuppressWarnings("unused")
    private boolean deleteHookRan;
    @SuppressWarnings("unused")
    private String lastOldName;
    @SuppressWarnings("unused")
    private Set<String> lastChangedAttributes;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a row
     * read back from the database.
     */
    public AuditedItem() {
    }

    public AuditedItem(@NotNull String name) {
        this.name = name;
    }

    /**
     * Stamps {@link #createdAt} — the notNull-filling hook (see the class Javadoc). Deliberately
     * {@code private}: same-class generated call sites need no accessor, whatever the hook's own access
     * level (hydration-member precedent).
     */
    @BeforeInsert
    private void onBeforeInsert() {
        insertHookRan = true;
        createdAt = Instant.now();
    }

    /**
     * Stamps {@link #updatedAt} and records {@code old}'s state (the previous synchronised snapshot,
     * {@code null} only if none has been captured yet) plus the exact set of attributes that changed
     * between it and {@code this}, via {@link KekropEntities#changedAttributes(KekropEntity, KekropEntity)}
     * — computed BEFORE {@link #updatedAt} is stamped, so the comparison reflects only what the caller
     * itself changed, not this hook's own write.
     */
    @BeforeUpdate
    private void onBeforeUpdate(@Nullable AuditedItem old) {
        lastOldName = old == null ? null : old.name;
        lastChangedAttributes = old == null ? null : KekropEntities.changedAttributes(old, this);
        updatedAt = Instant.now();
    }

    @BeforeDelete
    private void onBeforeDelete() {
        deleteHookRan = true;
    }

    public @Nullable String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = name;
    }

    public @Nullable Instant getCreatedAt() {
        return createdAt;
    }

    public @Nullable Instant getUpdatedAt() {
        return updatedAt;
    }

    public boolean insertHookRan() {
        return insertHookRan;
    }

    public boolean deleteHookRan() {
        return deleteHookRan;
    }

    public @Nullable String lastOldName() {
        return lastOldName;
    }

    public @Nullable Set<String> lastChangedAttributes() {
        return lastChangedAttributes;
    }
}

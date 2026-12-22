package org.kekrop.it.cross.entity;

import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.core.KekropEntities;
import org.kekrop.it.cross.audit.AuditedRelic;

/**
 * cross-module e2e fixture — {@code Vault extends AuditedRelic} (a THIRD, sibling reactor
 * module, {@code audit-donor-module}), a {@code @Table} entity that leaves its own {@code createdAt}/
 * {@code updatedAt} at their {@code @Table} defaults ({@code false}) — proving the monotone-OR
 * "donor-on, subclass-silent stays on" shape across the module boundary, for BOTH row-timestamp flags
 * at once, since {@link AuditedRelic} declares {@code createdAt = true, updatedAt = true}.
 *
 * <p>Also declares its own {@code @BeforeUpdate} hook, unrelated to the timestamp columns — the same
 * {@link KekropEntities#changedAttributes(KekropEntity, KekropEntity)} instrumentation pattern {@code
 * StampedAuditedItem} (sample-app) already uses — to prove the diff it reports never
 * includes {@code created_at}/{@code updated_at} even when both columns are donor-contributed rather
 * than declared on the entity's own {@code @Table}.
 */
@Table
public class Vault extends AuditedRelic implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    @SuppressWarnings("unused")
    private @Nullable Set<String> lastChangedAttributes;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public Vault() {
    }

    public Vault(@NotNull String name) {
        this.name = name;
    }

    @BeforeUpdate
    private void onBeforeUpdate(@Nullable Vault old) {
        lastChangedAttributes = old == null ? null : KekropEntities.changedAttributes(old, this);
    }

    public @Nullable String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = name;
    }

    public @Nullable Set<String> lastChangedAttributes() {
        return lastChangedAttributes;
    }
}

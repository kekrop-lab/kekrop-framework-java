package org.kekrop.it.sample;

import java.time.Instant;
import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.core.KekropEntities;

/**
 * QA e2e fixture (execution pass — real-database -trip): a SECOND, otherwise
 * unrelated {@code @Table} entity extending {@link AuditDonor} directly — the SAME top donor {@link
 * WidgetEntity} (via {@link VersionedDonor}), {@link GadgetEntity} and {@link TrackedWidgetEntity} all
 * share — proving two unrelated entities sharing one donor maintain fully independent snapshots (and
 * fully independent {@code changedAttributes} results) against a REAL database, not merely in-memory.
 */
@Table
public class TrackedGadgetEntity extends AuditDonor implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String sku;

    @SuppressWarnings("unused")
    private @Nullable Instant lastOldCreatedAt;
    @SuppressWarnings("unused")
    private @Nullable Set<String> lastChangedAttributes;

    public TrackedGadgetEntity() {
    }

    public TrackedGadgetEntity(@NotNull String sku) {
        this.sku = sku;
    }

    @BeforeUpdate
    private void onBeforeUpdate(@Nullable TrackedGadgetEntity old) {
        if (old != null) {
            lastOldCreatedAt = old.getCreatedAt();
            lastChangedAttributes = KekropEntities.changedAttributes(old, this);
        }
    }

    public @Nullable String getSku() {
        return sku;
    }

    public @Nullable Instant lastOldCreatedAt() {
        return lastOldCreatedAt;
    }

    public @Nullable Set<String> lastChangedAttributes() {
        return lastChangedAttributes;
    }
}

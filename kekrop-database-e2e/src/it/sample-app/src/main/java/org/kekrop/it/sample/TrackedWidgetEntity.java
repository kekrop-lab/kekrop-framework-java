package org.kekrop.it.sample;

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
 * QA e2e fixture (execution pass — real-database -trip): a {@code @Table}
 * entity on the SAME three-level donor chain {@link WidgetEntity} already uses ({@code
 * VersionedDonor -&gt; AuditDonor}), ALSO declaring {@code @BeforeUpdate} — combining
 * snapshot-copy fix with hook glue against a real PostgreSQL, which no existing e2e fixture does:
 * {@link AttributeInheritanceIT}'s {@code WidgetEntity}/{@code GadgetEntity} declare no hook at all, and
 * {@code LifecycleHooksIT}'s {@link AuditedItem} declares no donor chain at all.
 *
 * <p>{@link #onBeforeUpdate} records the "old" (last-synchronised) value of the donor-inherited {@code
 * revision} attribute plus the exact {@link KekropEntities#changedAttributes} set — computed the same
 * way a real consumer's own hook would, from inside the hook itself, so the driving IT suite observes
 * exactly what a user would see, never a reflective peek at framework internals.
 */
@Table
public class TrackedWidgetEntity extends VersionedDonor implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    @SuppressWarnings("unused")
    private @Nullable Integer lastOldRevision;
    @SuppressWarnings("unused")
    private boolean lastOldRevisionCaptured;
    @SuppressWarnings("unused")
    private @Nullable Set<String> lastChangedAttributes;

    public TrackedWidgetEntity() {
    }

    public TrackedWidgetEntity(@NotNull String name) {
        this.name = name;
    }

    @BeforeUpdate
    private void onBeforeUpdate(@Nullable TrackedWidgetEntity old) {
        if (old != null) {
            lastOldRevision = old.getRevision();
            lastOldRevisionCaptured = true;
            lastChangedAttributes = KekropEntities.changedAttributes(old, this);
        }
    }

    public @Nullable String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = name;
    }

    public @Nullable Integer lastOldRevision() {
        return lastOldRevision;
    }

    public boolean lastOldRevisionCaptured() {
        return lastOldRevisionCaptured;
    }

    public @Nullable Set<String> lastChangedAttributes() {
        return lastChangedAttributes;
    }
}

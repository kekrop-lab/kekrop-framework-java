package org.kekrop.it.sample;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * QA e2e fixture (real-database -trip): the MIDDLE link of the three-level
 * chain ({@link WidgetEntity} extends this, this extends {@link AuditDonor}) — a donor whose own
 * immediate superclass is ANOTHER donor, so its own woven members must chain into {@link AuditDonor}'s
 * via {@code super} before {@link WidgetEntity} adds its own.
 *
 * <p>{@link #revision} is a donor-owned, nullable {@code Integer} attribute — left {@code null} on one
 * row and set on another in the suite, proving a null-valued donor attribute round-trips correctly
 * through the write and read paths alike.
 */
@TableSuperclass
public class VersionedDonor extends AuditDonor {

    @Attribute(type = ColumnType.INT)
    private @Nullable Integer revision;

    @Attribute(type = ColumnType.BOOL, notNull = true)
    private Boolean archived = Boolean.FALSE;

    public @Nullable Integer getRevision() {
        return revision;
    }

    public void setRevision(@Nullable Integer revision) {
        this.revision = revision;
    }

    public Boolean getArchived() {
        return archived;
    }

    public void setArchived(Boolean archived) {
        this.archived = archived;
    }
}

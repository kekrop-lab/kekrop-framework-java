package org.kekrop.it.sample;

import java.time.Instant;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * QA e2e fixture (real-database -trip): the TOP {@code @TableSuperclass}
 * donor of both the two-level chain ({@link GadgetEntity} extends this directly) and the three-level
 * chain ({@link WidgetEntity} extends {@link VersionedDonor}, which extends this) — proving one donor
 * woven exactly once is correctly reused by two unrelated entities.
 *
 * <p>{@link #note} is deliberately NEVER set by either entity — it stays {@code null} through every
 * insert this suite performs, proving a donor-declared attribute the entity never touches persists and
 * reads back as a real {@code NULL} column, not merely "absent".
 */
@TableSuperclass
public class AuditDonor {

    @Attribute(type = ColumnType.TIMESTAMP, notNull = true)
    private Instant createdAt;

    @Attribute(type = ColumnType.STRING, length = 100)
    private @Nullable String note;

    public @Nullable Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public @Nullable String getNote() {
        return note;
    }
}

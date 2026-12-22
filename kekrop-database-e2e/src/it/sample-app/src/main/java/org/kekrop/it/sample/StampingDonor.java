package org.kekrop.it.sample;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * QA e2e fixture ("hooks plus attributes together", real-database -trip): a
 * {@code @TableSuperclass} donor whose own {@code @BeforeInsert} hook stamps its OWN {@code @Attribute}
 * field — the donor contributes both the column and the behaviour that fills it, proving the stamped
 * value actually reaches the persisted row through the donor's own generated hook glue and attribute
 * chain, not merely the in-memory instance.
 */
@TableSuperclass
public class StampingDonor {

    @Attribute(type = ColumnType.STRING, length = 50)
    private @Nullable String stampedBy;

    @BeforeInsert
    private void stamp() {
        stampedBy = "donor-hook";
    }

    public @Nullable String getStampedBy() {
        return stampedBy;
    }
}

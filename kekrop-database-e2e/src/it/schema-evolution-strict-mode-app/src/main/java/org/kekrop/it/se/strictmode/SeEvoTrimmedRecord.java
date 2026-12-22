package org.kekrop.it.se.strictmode;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * QA gap-probe: the standing end-to-end oracle for a {@code drop-column}
 * change-log entry preserving the surviving rows/columns. The pre-existing physical table already holds
 * an extra {@code legacy} column (raw SQL) this entity's model no longer declares; the covering
 * {@code drop-column} entry in {@code se_evo_trimmed_record/current.yaml} names it. See
 * {@code SeEvoTrimmedRecordIT}.
 */
@Table
public class SeEvoTrimmedRecord implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String keep;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public SeEvoTrimmedRecord() {
    }

    public @Nullable String getKeep() {
        return keep;
    }

    public void setKeep(@Nullable String keep) {
        this.keep = keep;
    }
}

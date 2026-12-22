package org.kekrop.it.se.strictmode;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * QA gap-probe: the standing end-to-end oracle for a {@code rename-table}
 * change-log entry preserving rows. The pre-existing physical table is
 * {@code kekrop_se_evo_widget_legacy} (raw SQL, no entity ever mapped it); this entity's own logical
 * table name — derived from the class name, the same convention every other fixture in this sandbox
 * follows — is {@code se_evo_widget_renamed}, and the covering {@code rename-table} entry in {@code
 * se_evo_widget_renamed/current.yaml} bridges the two. See {@code SeEvoWidgetRenamedIT}.
 */
@Table
public class SeEvoWidgetRenamed implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String label;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public SeEvoWidgetRenamed() {
    }

    public @Nullable String getLabel() {
        return label;
    }

    public void setLabel(@Nullable String label) {
        this.label = label;
    }
}

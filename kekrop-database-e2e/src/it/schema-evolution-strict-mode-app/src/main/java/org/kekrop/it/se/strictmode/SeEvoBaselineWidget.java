package org.kekrop.it.se.strictmode;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Schema-evolution "fresh database -&gt; baseline" oracle. Its own change-log
 * directory ({@code kekrop/schema-changes/se_evo_baseline_widget/}) carries only a pending {@code
 * current.yaml} entry naming a column ({@code legacy_name}) that never exists on this entity's own model
 * at all — if baseline genuinely ran it as real SQL against the freshly-created table, {@code open(...)}
 * would fail outright. Baseline instead only RECORDS every pending entry as already applied
 * without ever executing it, so {@code open(...)} succeeds — see {@code SeEvoBaselineIT}.
 */
@Table
public class SeEvoBaselineWidget implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public SeEvoBaselineWidget() {
    }

    public @Nullable String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = name;
    }
}

package org.kekrop.it.se.strictmode;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Schema-evolution "a divergent database refused with no data touched" oracle.
 * {@code email} is a user {@code NOT NULL} column with no covering change-log entry and no seed — adding
 * it to a table that already holds rows is destructive under and refuses the WHOLE plan in
 * {@code STRICT} mode, before any DDL runs. See {@code SeEvoDivergentAccountIT}.
 */
@Table
public class SeEvoDivergentAccount implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 200, notNull = true)
    private String email;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public SeEvoDivergentAccount() {
    }

    public @Nullable String getEmail() {
        return email;
    }

    public void setEmail(@Nullable String email) {
        this.email = email;
    }
}

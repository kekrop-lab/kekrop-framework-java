package org.kekrop.it.se.hotfix;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The schema-evolution hotfix oracle's own entity — declares the HOTFIX
 * change-log line's own final ('v2h') shape: {@code full_name} narrowed to length 50 (change-type,
 * {@code using: substring(full_name, 1, 50)}). Deliberately carries NO {@code loyalty_code} column: that
 * column belongs only to the sibling {@code schema-evolution-upgrade-app}'s own divergent 'v3' release,
 * which this artifact's own change-log tree never names — see {@code SeEvoCustomerHotfixIT}.
 */
@Table
public class SeEvoCustomer implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 50, notNull = true)
    private String fullName;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public SeEvoCustomer() {
    }

    public @Nullable String getFullName() {
        return fullName;
    }

    public void setFullName(@Nullable String fullName) {
        this.fullName = fullName;
    }
}

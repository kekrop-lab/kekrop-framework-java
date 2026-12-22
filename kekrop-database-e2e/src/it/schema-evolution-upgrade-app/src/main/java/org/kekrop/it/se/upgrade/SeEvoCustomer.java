package org.kekrop.it.se.upgrade;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The schema-evolution upgrade oracle's own entity — declares the change log's
 * OWN final ('v3') shape: {@code full_name} ('v2''s rename-column target) plus {@code loyalty_code}
 * ('v3''s add-column target, backfilled via {@code fill: random-uuid}). Reconciliation converges to a
 * no-op plan once the whole {@code se_evo_customer} change-log history
 * ({@code kekrop/schema-changes/se_evo_customer/}) has applied against a pre-existing database — see
 * {@code SeEvoCustomerUpgradeIT}.
 */
@Table
public class SeEvoCustomer implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 255, notNull = true)
    private String fullName;

    @Attribute(type = ColumnType.STRING, length = 36, notNull = true)
    private String loyaltyCode;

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

    public @Nullable String getLoyaltyCode() {
        return loyaltyCode;
    }

    public void setLoyaltyCode(@NotNull String loyaltyCode) {
        this.loyaltyCode = loyaltyCode;
    }
}

package org.kekrop.it.sample;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * QA e2e fixture (real-database -trip): the {@code @Table} half of {@link
 * StampingDonor}'s two-level chain. Declares its own, unrelated attribute and no hook of its own, so
 * {@link StampingDonor}'s own {@code @BeforeInsert} is the ONLY hook in the visible chain, reached purely
 * through this entity's own relay-only generated {@code kekropBeforeInsert}.
 */
@Table
public class StampedGadgetEntity extends StampingDonor implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String sku;

    public StampedGadgetEntity() {
    }

    public StampedGadgetEntity(@NotNull String sku) {
        this.sku = sku;
    }

    public @Nullable String getSku() {
        return sku;
    }
}

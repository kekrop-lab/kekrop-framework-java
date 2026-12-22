package org.kekrop.it.dep.entity;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The one entity of a dependency-entities-* sandbox's entity module: physical table {@code kekrop_dep_gadget}
 * (default prefix) with a single {@code status} column. The sealed {@code v1.0.yaml} in the assembling module
 * records the {@code status} shape of this same table.
 */
@Table(name = "dep_gadget")
public class DepGadget implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 40, notNull = true)
    private String status;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a row.
     */
    public DepGadget() {
    }

    public @Nullable String getStatus() {
        return status;
    }

    public void setStatus(@Nullable String status) {
        this.status = status;
    }
}

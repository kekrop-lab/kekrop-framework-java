package org.kekrop.it.sample;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The e2e slice's standing oracle for {@code externalId} donor-to-subclass composition:
 * a plain {@code @Table} entity (own {@code externalId} left at its default, {@code false})
 * extending {@link ExternalIdDonor}, whose {@code @TableSuperclass(externalId = true)} must reach this
 * entity's EFFECTIVE flag via monotone OR up the chain — the same real handler/{@code CrudExecutor}
 * write path {@link ExternalIdEntity} exercises for the entity-declared-flag case, exercised here for
 * the donor-declared-flag case instead.
 */
@Table
public class ExternalIdGadgetEntity extends ExternalIdDonor implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String sku;

    public ExternalIdGadgetEntity() {
    }

    public ExternalIdGadgetEntity(@NotNull String sku) {
        this.sku = sku;
    }

    public @Nullable String getSku() {
        return sku;
    }
}

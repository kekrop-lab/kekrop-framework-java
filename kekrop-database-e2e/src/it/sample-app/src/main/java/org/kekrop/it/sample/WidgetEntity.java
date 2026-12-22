package org.kekrop.it.sample;

import java.math.BigDecimal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * QA e2e fixture (real-database -trip): the THREE-LEVEL chain's {@code
 * @Table} entity — {@code WidgetEntity extends VersionedDonor extends AuditDonor}. Its own woven
 * members must call into {@code VersionedDonor}'s generated {@code kekropHydrateAttributes}/{@code
 * kekropAttributeValue}, which in turn call into {@code AuditDonor}'s, hydrating/reading all three
 * levels' own fields through the two-hop {@code super} chain.
 */
@Table
public class WidgetEntity extends VersionedDonor implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    @Attribute(type = ColumnType.DECIMAL, precision = 10, scale = 2, notNull = true)
    private BigDecimal price;

    public WidgetEntity() {
    }

    public WidgetEntity(@NotNull String name, @NotNull BigDecimal price) {
        this.name = name;
        this.price = price;
    }

    public @Nullable String getName() {
        return name;
    }

    public @Nullable BigDecimal getPrice() {
        return price;
    }
}

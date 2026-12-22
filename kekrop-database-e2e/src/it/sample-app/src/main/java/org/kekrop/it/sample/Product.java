package org.kekrop.it.sample;

import java.math.BigDecimal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Table;

/**
 * The e2e slice's sample entity ({@code DATABASE-E2E-SANDBOX-9}): a minimal but
 * real {@code @Table} entity wired exactly as an end user would write one.
 *
 * <p>Deliberately declares NO {@code id}/{@code save}/{@code delete} override — every contract
 * method on this class is left to the {@code kekrop-database-handler} build-time codegen.
 * This is the behavioral proof the e2e oracle's assertion 1 needs: calling any of the three on a
 * processed instance of this class must exercise the REAL generated body, not {@link KekropEntity}'s
 * own diagnostic-throw default.
 */
@Table
public class Product implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    @Attribute(type = ColumnType.DECIMAL, precision = 10, scale = 2, notNull = true)
    private BigDecimal price;

    @Attribute(type = ColumnType.INT, notNull = true)
    private Integer quantity;

    @Attribute(type = ColumnType.BOOL, notNull = true)
    private Boolean active;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public Product() {
    }

    public Product(@NotNull String name, @NotNull BigDecimal price, @NotNull Integer quantity,
                    @NotNull Boolean active) {
        this.name = name;
        this.price = price;
        this.quantity = quantity;
        this.active = active;
    }

    public @Nullable String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = name;
    }

    public @Nullable BigDecimal getPrice() {
        return price;
    }

    public void setPrice(@Nullable BigDecimal price) {
        this.price = price;
    }

    public @Nullable Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(@Nullable Integer quantity) {
        this.quantity = quantity;
    }

    public @Nullable Boolean getActive() {
        return active;
    }

    public void setActive(@Nullable Boolean active) {
        this.active = active;
    }
}

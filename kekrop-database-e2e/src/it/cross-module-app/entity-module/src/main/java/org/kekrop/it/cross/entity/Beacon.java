package org.kekrop.it.cross.entity;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.it.cross.donor.Creature;

/**
 * cross-module e2e fixture — {@code Beacon extends Creature} (donor-module's EXISTING
 * {@code Base -> Creature} chain, — neither level declares either row-timestamp flag, i.e.
 * "donor-off"), a {@code @Table(updatedAt = true)} entity that turns {@code updatedAt} ON itself while
 * leaving {@code createdAt} untouched — proving the complementary monotone-OR "donor-off, subclass-on
 * turns on" shape, across the SAME module boundary already established, without perturbing {@link
 * Player}'s or {@link Monster}'s own fixtures or assertions.
 */
@Table(updatedAt = true)
public class Beacon extends Creature implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 50, notNull = true)
    private String location;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public Beacon() {
    }

    public Beacon(@NotNull String location) {
        this.location = location;
    }

    public @NotNull String getLocation() {
        return location;
    }

    public void setLocation(@NotNull String location) {
        this.location = location;
    }
}

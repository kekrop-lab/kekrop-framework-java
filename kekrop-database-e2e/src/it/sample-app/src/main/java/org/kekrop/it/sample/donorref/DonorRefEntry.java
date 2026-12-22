package org.kekrop.it.sample.donorref;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A tree node: its donor-declared {@code parentId} is a foreign key to this entity's own table. */
@Table
public class DonorRefEntry extends DonorRefEntryBase<DonorRefEntry> implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String label;

    public DonorRefEntry() {
    }

    public DonorRefEntry(@NotNull String label) {
        this.label = label;
    }

    public @Nullable String getLabel() {
        return label;
    }
}

package org.kekrop.it.sample.donorref;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A second plain entity, the other binding target of {@link DonorRefNameBase}. */
@Table
public class DonorRefShelf implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String label;

    public DonorRefShelf() {
    }

    public DonorRefShelf(@NotNull String label) {
        this.label = label;
    }

    public @Nullable String getLabel() {
        return label;
    }
}

package org.kekrop.it.sample.donorref;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Binds the same {@link DonorRefNameBase} to a different table: {@link DonorRefShelf}. */
@Table
public class DonorRefShelfName extends DonorRefNameBase<DonorRefShelf> implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String text;

    public DonorRefShelfName() {
    }

    public DonorRefShelfName(@Nullable Long entryId, @NotNull String text) {
        setEntryId(entryId);
        this.text = text;
    }

    public @Nullable String getText() {
        return text;
    }
}

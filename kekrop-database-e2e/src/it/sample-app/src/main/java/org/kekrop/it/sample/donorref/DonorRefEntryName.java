package org.kekrop.it.sample.donorref;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Binds {@link DonorRefNameBase}'s parameter to {@link DonorRefEntry}. */
@Table
public class DonorRefEntryName extends DonorRefNameBase<DonorRefEntry> implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String text;

    public DonorRefEntryName() {
    }

    public DonorRefEntryName(@Nullable Long entryId, @NotNull String text) {
        setEntryId(entryId);
        this.text = text;
    }

    public @Nullable String getText() {
        return text;
    }
}

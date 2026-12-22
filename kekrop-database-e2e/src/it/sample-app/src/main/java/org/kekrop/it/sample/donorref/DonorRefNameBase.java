package org.kekrop.it.sample.donorref;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Generic donor of the generic-donor-reference oracle: {@code entryId} references the type parameter
 * {@code E}, which each {@code @Table} subclass binds in its {@code extends} clause.
 */
@TableSuperclass
public abstract class DonorRefNameBase<E> {

    @Attribute(type = ColumnType.LONG, notNull = true, referencesParameter = "E")
    private @Nullable Long entryId;

    public @Nullable Long getEntryId() {
        return entryId;
    }

    public void setEntryId(@Nullable Long entryId) {
        this.entryId = entryId;
    }
}

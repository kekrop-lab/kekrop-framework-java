package org.kekrop.it.sample.donorref;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Self-reference donor of the generic-donor-reference oracle: {@code parentId} references the type
 * parameter {@code S}, which the one {@code @Table} subclass ({@link DonorRefEntry}) binds to itself.
 */
@TableSuperclass
public abstract class DonorRefEntryBase<S extends DonorRefEntryBase<S>> {

    @Attribute(type = ColumnType.LONG, referencesParameter = "S")
    private @Nullable Long parentId;

    public @Nullable Long getParentId() {
        return parentId;
    }

    public void setParentId(@Nullable Long parentId) {
        this.parentId = parentId;
    }
}

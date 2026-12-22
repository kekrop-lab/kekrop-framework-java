package org.kekrop.it.sample;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A hook-free {@code @Table} entity with a unique index on {@code code}, the subject of {@code UpsertIT}:
 * its handler-generated access declares no hook, so an upsert on it takes the single-statement path.
 */
@Table(externalId = true, createdAt = true, updatedAt = true, indexes = {
        @Index(columns = "code", unique = true)
})
public class SkuEntity implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 40, notNull = true)
    private String code;

    @Attribute(type = ColumnType.STRING, length = 100)
    private @Nullable String label;

    public SkuEntity() {
    }

    public SkuEntity(@NotNull String code, @Nullable String label) {
        this.code = code;
        this.label = label;
    }

    public @Nullable String getCode() {
        return code;
    }

    public @Nullable String getLabel() {
        return label;
    }
}

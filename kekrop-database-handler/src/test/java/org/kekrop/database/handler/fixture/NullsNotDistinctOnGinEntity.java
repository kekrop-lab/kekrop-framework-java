package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * nullsNotDistinct on a unique GIN index over a JSONB column: the build must fail, once for the unique GIN
 * index and once for the flag on a GIN index.
 */
@Table(
        indexes = {
            @Index(
                    columns = "doc",
                    method = IndexMethod.GIN,
                    unique = true,
                    nullsNotDistinct = true)
        })
public class NullsNotDistinctOnGinEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

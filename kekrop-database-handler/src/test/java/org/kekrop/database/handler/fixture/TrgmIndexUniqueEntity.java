package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A unique GIN index with TRGM_OPS over a STRING column: the build must fail on uniqueness alone.
 */
@Table(
        indexes = {
            @Index(
                    columns = "name",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.TRGM_OPS,
                    unique = true)
        })
public class TrgmIndexUniqueEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;
}

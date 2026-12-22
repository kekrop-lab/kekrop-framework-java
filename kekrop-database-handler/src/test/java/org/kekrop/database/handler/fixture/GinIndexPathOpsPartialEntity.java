package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A partial GIN index (a where predicate) over a JSONB column with JSONB_PATH_OPS: a valid entity.
 */
@Table(
        indexes = {
            @Index(
                    columns = "doc",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.JSONB_PATH_OPS,
                    where = "doc IS NOT NULL")
        })
public class GinIndexPathOpsPartialEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

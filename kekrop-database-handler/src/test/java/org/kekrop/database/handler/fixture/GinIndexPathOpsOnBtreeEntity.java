package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * JSONB_PATH_OPS on an index whose method is the default BTREE: the build must fail.
 */
@Table(indexes = {@Index(columns = "doc", operatorClass = GinOperatorClass.JSONB_PATH_OPS)})
public class GinIndexPathOpsOnBtreeEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

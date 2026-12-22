package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * TRGM_OPS on an index whose method is the default BTREE, over a STRING column: the build must fail.
 */
@Table(indexes = {@Index(columns = "name", operatorClass = GinOperatorClass.TRGM_OPS)})
public class TrgmIndexOnBtreeEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;
}

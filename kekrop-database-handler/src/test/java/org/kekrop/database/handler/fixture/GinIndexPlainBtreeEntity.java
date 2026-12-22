package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A plain B-tree index with neither method nor operator class set, and one that states BTREE with the
 * default JSONB_OPS: both valid, both BTREE with JSONB_OPS in the baked metadata.
 */
@Table(
        indexes = {
            @Index(columns = "label"),
            @Index(
                    columns = "doc",
                    method = IndexMethod.BTREE,
                    operatorClass = GinOperatorClass.JSONB_OPS)
        })
public class GinIndexPlainBtreeEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

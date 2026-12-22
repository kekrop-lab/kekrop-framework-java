package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Three independent index violations on one entity (a GIN over a STRING column, a unique GIN over a JSONB
 * column, JSONB_PATH_OPS on a BTREE): one complete report holding all three.
 */
@Table(
        indexes = {
            @Index(columns = "label", method = IndexMethod.GIN),
            @Index(columns = "doc", method = IndexMethod.GIN, unique = true),
            @Index(
                    columns = "doc",
                    method = IndexMethod.BTREE,
                    operatorClass = GinOperatorClass.JSONB_PATH_OPS)
        })
public class GinIndexAllViolationsEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

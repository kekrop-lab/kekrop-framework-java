package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A GIN index with an explicit JSONB_OPS over a STRING column and a GIN index with JSONB_PATH_OPS over a TEXT
 * column: two violations, the JSONB operator classes still need JSONB columns.
 */
@Table(
        indexes = {
            @Index(
                    columns = "label",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.JSONB_OPS),
            @Index(
                    columns = "body",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.JSONB_PATH_OPS)
        })
public class JsonbOpsOverTextEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TEXT)
    private String body;
}

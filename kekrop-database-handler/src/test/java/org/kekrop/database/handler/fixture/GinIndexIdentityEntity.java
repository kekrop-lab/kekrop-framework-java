package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Indexes over one JSONB column that differ only in method or operator class: a BTREE, a GIN with the default
 * class, a GIN with the class stated explicitly (the same definition as the previous one) and a GIN with
 * JSONB_PATH_OPS. Three distinct definitions must survive.
 */
@Table(
        indexes = {
            @Index(columns = "doc"),
            @Index(columns = "doc", method = IndexMethod.GIN),
            @Index(
                    columns = "doc",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.JSONB_OPS),
            @Index(
                    columns = "doc",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.JSONB_PATH_OPS)
        })
public class GinIndexIdentityEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

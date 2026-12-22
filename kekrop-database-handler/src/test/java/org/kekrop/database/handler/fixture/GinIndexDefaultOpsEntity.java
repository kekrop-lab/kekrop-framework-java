package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A GIN index over a JSONB column with the default operator class: a valid entity.
 */
@Table(indexes = {@Index(columns = "doc", method = IndexMethod.GIN)})
public class GinIndexDefaultOpsEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

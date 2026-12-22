package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A GIN index naming a column no attribute matches: only the existence violation is reported, the
 * GIN-over-non-JSONB rule never fires a second time for the same column.
 */
@Table(indexes = {@Index(columns = "ghost", method = IndexMethod.GIN)})
public class GinIndexGhostColumnEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

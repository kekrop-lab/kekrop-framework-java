package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A GIN index over a JSONB column and a STRING column: the build must fail, naming the STRING one.
 */
@Table(
        indexes = {
            @Index(
                    columns = {"doc", "label"},
                    method = IndexMethod.GIN)
        })
public class GinIndexOverStringEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A GIN index with TRGM_OPS over a STRING column and a JSONB column: the build must fail, naming the JSONB
 * one.
 */
@Table(
        indexes = {
            @Index(
                    columns = {"name", "doc"},
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.TRGM_OPS)
        })
public class TrgmIndexOverJsonbEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

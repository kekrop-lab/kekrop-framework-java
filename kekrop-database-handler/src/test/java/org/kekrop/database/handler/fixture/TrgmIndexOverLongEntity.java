package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A GIN index with TRGM_OPS over a STRING column and a LONG column: the build must fail, naming the LONG
 * one only.
 */
@Table(
        indexes = {
            @Index(
                    columns = {"name", "counter"},
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.TRGM_OPS)
        })
public class TrgmIndexOverLongEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG)
    private Long counter;
}

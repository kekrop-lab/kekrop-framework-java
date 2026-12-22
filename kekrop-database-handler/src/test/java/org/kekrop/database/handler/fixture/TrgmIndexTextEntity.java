package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Two GIN indexes with TRGM_OPS: one over a STRING and a TEXT column together, one partial (a where
 * predicate) over the TEXT column alone: a valid entity.
 */
@Table(
        indexes = {
            @Index(
                    columns = {"title", "body"},
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.TRGM_OPS),
            @Index(
                    columns = "body",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.TRGM_OPS,
                    where = "body IS NOT NULL")
        })
public class TrgmIndexTextEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String title;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TEXT)
    private String body;
}

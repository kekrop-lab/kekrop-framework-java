package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Unique B-tree indexes with nullsNotDistinct, with and without a where predicate, beside a plain unique
 * index over the same column, a plain non-unique index and a flagged index declared twice: all valid; the
 * flag reaches the baked metadata and the duplicate declaration collapses.
 */
@Table(
        indexes = {
            @Index(columns = "email", unique = true, nullsNotDistinct = true),
            @Index(
                    columns = {"email", "tenant"},
                    unique = true,
                    nullsNotDistinct = true,
                    where = "tenant IS NOT NULL"),
            @Index(columns = "email", unique = true),
            @Index(columns = "email", unique = true, nullsNotDistinct = true),
            @Index(columns = "tenant")
        })
public class NullsNotDistinctValidEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String email;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String tenant;
}

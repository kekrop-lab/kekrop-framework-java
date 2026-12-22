package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * nullsNotDistinct on a non-unique index: the build must fail.
 */
@Table(indexes = {@Index(columns = "email", nullsNotDistinct = true)})
public class NullsNotDistinctWithoutUniqueEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String email;
}

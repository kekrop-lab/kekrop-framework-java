package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A valid {@link Table @Table} entity with a collated {@code STRING}, a collated {@code TEXT} and a plain
 * {@code STRING} attribute, the model side of the collation-aware change-log oracles: its physical table is
 * {@code kekrop_change_log_collation_entity}.
 */
@Table
public class ChangeLogCollationEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, length = 50, collation = "C")
    private String title;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TEXT, collation = "C")
    private String body;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, length = 50)
    private String tag;
}

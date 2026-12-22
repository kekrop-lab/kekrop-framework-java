package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A valid {@link Table @Table} entity carrying a nullable {@code LONG} column, the model side of the
 * {@code add-column} constant-fill load-and-run oracle: its physical table is {@code kekrop_valid_fill_entity}.
 */
@Table
public class ValidFillEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG)
    private Long score;
}

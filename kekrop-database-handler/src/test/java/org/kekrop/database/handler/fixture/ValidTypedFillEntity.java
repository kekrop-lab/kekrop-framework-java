package org.kekrop.database.handler.fixture;

import java.util.UUID;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A valid {@link Table @Table} entity carrying one nullable column of each type a typed {@code add-column}
 * constant fill accepts besides {@code LONG}, the model side of the typed constant-fill load-and-run oracle
 * (DATABASE-HANDLER-CHANGELOG-11): its physical table is {@code kekrop_valid_typed_fill_entity}.
 */
@Table
public class ValidTypedFillEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.INT)
    private Integer quantity;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BOOL)
    private Boolean active;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TEXT)
    private String notes;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private UUID reference;
}

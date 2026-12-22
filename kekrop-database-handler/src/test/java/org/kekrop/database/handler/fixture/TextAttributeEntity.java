package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@link Table @Table} entity with one {@code TEXT} attribute (fact DATABASE-HANDLER-HYDRATION-3). */
@Table
public class TextAttributeEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TEXT)
    private String notes;
}

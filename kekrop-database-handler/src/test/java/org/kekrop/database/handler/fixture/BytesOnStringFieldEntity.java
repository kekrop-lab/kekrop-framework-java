package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A BYTES attribute on a String field. */
@Table
public class BytesOnStringFieldEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private String data;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@code BYTES} attribute declaring a {@code precision}, a parameter its kind LENGTH does not take. */
@Table
public class BytesPrecisionEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, precision = 5)
    private byte[] data;
}

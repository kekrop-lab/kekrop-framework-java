package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@code BYTES} attribute declaring {@code length = 0}, which no value could satisfy. */
@Table
public class BytesLengthZeroEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, length = 0)
    private byte[] data;
}

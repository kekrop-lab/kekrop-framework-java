package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@code BYTES} attribute declaring {@code length = -2}, below the {@code -1} that means no limit. */
@Table
public class BytesLengthBelowMinusOneEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, length = -2)
    private byte[] data;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A donor with a {@code BYTES} attribute declaring {@code length = 0}. */
@TableSuperclass
public class BytesLengthZeroDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, length = 0)
    private byte[] data;
}

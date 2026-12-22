package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@link Table @Table} entity with a {@code byte[]} attribute of every {@code BYTES} shape: no limit by default, a declared limit and notNull, and an explicit {@code -1}. */
@Table
public class BytesColumnEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private byte[] data;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, notNull = true, length = 1024)
    private byte[] limited;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, length = -1)
    private byte[] unbounded;
}

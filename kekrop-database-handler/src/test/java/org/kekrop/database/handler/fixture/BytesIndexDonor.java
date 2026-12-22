package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/** A donor declaring an index over its own {@code BYTES} column. */
@TableSuperclass(indexes = {@Index(columns = "data")})
public class BytesIndexDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private byte[] data;
}

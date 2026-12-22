package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A valid donor contributing one {@code byte[]} attribute of logical type {@code BYTES} with a limit. */
@TableSuperclass
public class BytesColumnDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, length = 16)
    private byte[] donated;
}

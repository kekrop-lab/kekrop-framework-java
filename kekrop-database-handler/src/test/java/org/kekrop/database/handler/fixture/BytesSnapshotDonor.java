package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A donor contributing one {@code BYTES} attribute to the snapshot copy of its subclass. */
@TableSuperclass
public class BytesSnapshotDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private byte[] donatedData;
}

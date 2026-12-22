package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A donor byte[] field whose attribute names STRING. */
@TableSuperclass
public class BytesFieldWithStringTypeDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private byte[] data;
}

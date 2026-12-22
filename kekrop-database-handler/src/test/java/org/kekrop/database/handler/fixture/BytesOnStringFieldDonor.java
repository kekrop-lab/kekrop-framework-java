package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A donor BYTES attribute on a String field. */
@TableSuperclass
public class BytesOnStringFieldDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private String data;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A donor declaring an {@code ENUM} attribute (fact DATABASE-HANDLER-ENUM-7, donor path). */
@TableSuperclass
public class EnumDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.ENUM, length = 10)
    private EnumAttributeStatus donorStatus;
}

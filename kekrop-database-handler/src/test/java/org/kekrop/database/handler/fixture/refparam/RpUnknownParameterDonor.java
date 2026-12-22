package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** Error: {@code referencesParameter} names no type parameter of the donor. */
@TableSuperclass
public abstract class RpUnknownParameterDonor<E> {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, referencesParameter = "Missing")
    private Long ghostId;
}

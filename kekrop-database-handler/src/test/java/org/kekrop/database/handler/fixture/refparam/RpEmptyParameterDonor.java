package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** An explicit {@code referencesParameter = ""}, redundant with the default: an ordinary attribute. */
@TableSuperclass
public abstract class RpEmptyParameterDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, referencesParameter = "")
    private Long plainId;
}

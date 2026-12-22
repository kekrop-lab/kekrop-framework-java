package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** Error: {@code E} is a parameter of the superclass {@link RpNameBase}, not declared by this donor. */
@TableSuperclass
public abstract class RpSuperParameterDonor<F> extends RpNameBase<F> {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, referencesParameter = "E")
    private Long inheritedId;
}

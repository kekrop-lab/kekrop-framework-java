package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** Error: {@code referencesParameter} on a non-{@code LONG} attribute. */
@TableSuperclass
public abstract class RpNonLongDonor<E> {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, referencesParameter = "E")
    private String label;
}

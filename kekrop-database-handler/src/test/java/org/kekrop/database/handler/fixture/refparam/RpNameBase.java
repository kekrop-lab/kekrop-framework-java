package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** Donor with two parameter references, both through {@code E}. */
@TableSuperclass
public abstract class RpNameBase<E> {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, notNull = true, referencesParameter = "E")
    private Long entryId;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, referencesParameter = "E")
    private Long parentId;
}

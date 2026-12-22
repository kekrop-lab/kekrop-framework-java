package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** Self-reference donor: {@code parentId} references the parameter {@code S}, bound by the entity to itself. */
@TableSuperclass
public abstract class RpEntryBase<S extends RpEntryBase<S>> {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, referencesParameter = "S")
    private Long parentId;
}

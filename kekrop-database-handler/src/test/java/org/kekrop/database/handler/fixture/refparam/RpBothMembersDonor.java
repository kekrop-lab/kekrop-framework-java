package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** Error: {@code references} together with {@code referencesParameter}. */
@TableSuperclass
public abstract class RpBothMembersDonor<E> {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, references = RpRaceEntry.class, referencesParameter = "E")
    private Long bothId;
}

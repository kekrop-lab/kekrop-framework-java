package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Error: {@code referencesParameter} on a field of the {@code @Table} class itself. */
@Table
public class RpOwnFieldEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, referencesParameter = "E")
    private Long ownId;
}

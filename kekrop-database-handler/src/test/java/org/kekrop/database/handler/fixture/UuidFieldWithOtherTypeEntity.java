package org.kekrop.database.handler.fixture;

import java.util.UUID;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@code java.util.UUID} field declared as logical type {@code STRING}: it must be {@code UUID}. */
@Table
public class UuidFieldWithOtherTypeEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private UUID token;
}

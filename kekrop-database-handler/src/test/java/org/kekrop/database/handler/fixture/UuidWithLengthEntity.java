package org.kekrop.database.handler.fixture;

import java.util.UUID;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@code UUID} attribute carrying a {@code length}, a parameter its parameter kind NONE does not take. */
@Table
public class UuidWithLengthEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID, length = 10)
    private UUID token;
}

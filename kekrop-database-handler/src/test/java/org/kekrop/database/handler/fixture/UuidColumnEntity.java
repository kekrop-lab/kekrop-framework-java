package org.kekrop.database.handler.fixture;

import java.util.UUID;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity with a nullable and a {@code notNull} {@code java.util.UUID} attribute of
 * logical type {@code UUID}: valid, and baked with no length, precision or scale.
 */
@Table
public class UuidColumnEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private UUID token;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID, notNull = true)
    private UUID owner;
}

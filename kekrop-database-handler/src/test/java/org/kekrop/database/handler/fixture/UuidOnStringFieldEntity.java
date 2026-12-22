package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@code String} field declared as logical type {@code UUID}: only {@code java.util.UUID} is accepted. */
@Table
public class UuidOnStringFieldEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private String token;
}

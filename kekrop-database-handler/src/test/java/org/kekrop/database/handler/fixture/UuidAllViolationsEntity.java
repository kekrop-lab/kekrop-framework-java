package org.kekrop.database.handler.fixture;

import java.util.UUID;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** One UUID violation of each kind (wrong Java type, wrong logical type, inapplicable length) in one entity. */
@Table
public class UuidAllViolationsEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private String asText;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private UUID asString;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID, length = 10)
    private UUID withLength;
}

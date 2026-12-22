package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * An entity whose {@code INT} attribute is declared with a collation: only {@code STRING} and {@code
 * TEXT} accept one. The compiled fixture carries no collation, because the annotation member does not exist
 * at the test-first stage; {@code TableHandlerCollationEngineIntegrationTest} adds the member to the
 * annotation in the {@code .class} bytes before the engine runs.
 */
@Table
public class CollationOnIntegerEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.INT)
    private Integer quantity;
}

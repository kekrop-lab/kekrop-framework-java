package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * An entity with one {@code STRING} and one {@code TEXT} attribute, each declared with a collation: valid.
 * The compiled fixture carries no collation, because the annotation member does not exist at the test-first
 * stage; {@code TableHandlerCollationEngineIntegrationTest} adds the member to the annotation in the {@code
 * .class} bytes before the engine runs.
 */
@Table
public class CollationOnTextColumnsEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, length = 50)
    private String title;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TEXT)
    private String body;
}

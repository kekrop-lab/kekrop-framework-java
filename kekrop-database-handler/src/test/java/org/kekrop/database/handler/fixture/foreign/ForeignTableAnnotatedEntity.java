package org.kekrop.database.handler.fixture.foreign;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;

/**
 * Carries the foreign {@link Table} annotation and a primitive {@code @Attribute} field that
 * {@code TableHandler} would reject if it handled this class (fact DATABASE-HANDLER-VALIDATION-16).
 */
@Table
public class ForeignTableAnnotatedEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.INT)
    private int count;
}

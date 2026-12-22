package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity declaring TWO {@code @Attribute} fields that resolve to the SAME
 * logical/column name — the duplicate-name validation: {@code
 * userName} derives the snake_case naming default {@code "user_name"}, and {@code legacy}
 * explicitly overrides {@code @Attribute.name} to that exact same value.
 */
@Table
public class DuplicateAttributeNameEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String userName;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "user_name")
    private String legacy;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity whose sole {@code @Attribute} field is declared {@code final} — the
 * final-field validation: {@code kekropFromRow} writes every attribute field outside
 * {@code <init>}, which the JVM spec forbids for a {@code final} field, so this must fail the build,
 * addressed by this entity's class name and the offending field's name.
 */
@Table
public class FinalAttributeFieldEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private final String name = "fixed";
}

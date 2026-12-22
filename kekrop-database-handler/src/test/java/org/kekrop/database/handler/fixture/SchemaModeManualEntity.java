package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity with a non-default {@link SchemaMode} — the registrar must bake that
 * constant into its {@code TableMeta} (fact DATABASE-HANDLER-META-1).
 */
@Table(schemaMode = SchemaMode.MANUAL)
public class SchemaModeManualEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

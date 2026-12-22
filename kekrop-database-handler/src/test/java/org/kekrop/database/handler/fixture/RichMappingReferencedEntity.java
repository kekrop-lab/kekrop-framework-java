package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The {@code references} target for {@link RichMappingEntity}: a
 * second, independently valid {@link Table @Table} entity with an explicit table name, used to prove
 * that a baked {@code AttributeMeta.referenceTable} resolves to the TARGET's own logical table name
 * (not its Java class/qualified name).
 */
@Table(name = "rich_owner")
public class RichMappingReferencedEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

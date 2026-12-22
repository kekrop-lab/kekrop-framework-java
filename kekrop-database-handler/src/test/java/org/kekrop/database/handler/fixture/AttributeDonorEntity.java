package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The TWO-LEVEL chain fixture: a {@link Table @Table} entity whose IMMEDIATE
 * superclass is the {@link AttributeDonorBase} donor. Its own {@code @Attribute} field ({@code name}) is
 * declared alongside the donor's {@code createdAt} — the woven result must carry BOTH in {@code
 * TableMeta}, hydrate BOTH from a {@code ResultSet}, and read BOTH back through the generated {@code
 * kekropAttributeValue} chain.
 */
@Table
public class AttributeDonorEntity extends AttributeDonorBase implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;
}

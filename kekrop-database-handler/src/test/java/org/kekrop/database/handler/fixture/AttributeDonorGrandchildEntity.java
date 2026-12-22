package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The THREE-LEVEL chain fixture: a {@link Table @Table} entity whose IMMEDIATE
 * superclass is the {@link AttributeDonorParent} donor, itself extending {@link AttributeDonorBase}. The
 * woven result must carry all three classes' own {@code @Attribute} fields ({@code createdAt}, {@code
 * updatedAt}, {@code name}) in {@code TableMeta} and hydrate/read all three through the two-hop {@code
 * super} chain ({@code AttributeDonorGrandchildEntity} calls into {@code AttributeDonorParent}, which
 * calls into {@code AttributeDonorBase}).
 */
@Table
public class AttributeDonorGrandchildEntity extends AttributeDonorParent implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;
}

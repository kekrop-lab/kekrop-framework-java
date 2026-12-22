package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * — two-level chain: a {@link Table @Table} entity whose IMMEDIATE superclass is
 * {@link IndexDonorDeclaredTwoLevelDonor}, declaring NO index of its own. Its baked {@code TableMeta}
 * must carry exactly the donor's own {@code @Index} — materialized on this entity's own table, not
 * shared with the donor (which has no table at all).
 */
@Table
public class IndexDonorDeclaredTwoLevelEntity extends IndexDonorDeclaredTwoLevelDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

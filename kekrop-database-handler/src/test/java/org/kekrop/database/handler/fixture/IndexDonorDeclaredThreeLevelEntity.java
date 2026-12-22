package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * — three-level chain: a {@link Table @Table} entity whose IMMEDIATE superclass is
 * {@link IndexDonorDeclaredThreeLevelParentDonor}, itself extending {@link
 * IndexDonorDeclaredThreeLevelGrandparentDonor}. Declares NO index of its own — its baked {@code
 * TableMeta} must still carry the GRANDPARENT donor's index, two hops away.
 */
@Table
public class IndexDonorDeclaredThreeLevelEntity extends IndexDonorDeclaredThreeLevelParentDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

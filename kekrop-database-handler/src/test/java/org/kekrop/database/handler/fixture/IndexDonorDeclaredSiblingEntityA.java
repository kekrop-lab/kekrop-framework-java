package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * — shared-donor probe: a {@code @Table} entity sharing {@link
 * IndexDonorDeclaredTwoLevelDonor} with {@link IndexDonorDeclaredSiblingEntityB} — TWO UNRELATED entities
 * extending the SAME index-declaring donor within a single engine run. Each must materialize its OWN,
 * independent copy of the donor's index on its OWN table ("no shared index, no cross-table
 * object" contract), regardless of the other sibling being woven in the same pass.
 */
@Table
public class IndexDonorDeclaredSiblingEntityA extends IndexDonorDeclaredTwoLevelDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String labelA;
}

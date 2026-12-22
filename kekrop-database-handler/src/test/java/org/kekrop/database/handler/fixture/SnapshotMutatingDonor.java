package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Execution fixture (x interplay): a donor whose OWN {@code @BeforeUpdate}
 * hook mutates its OWN {@code @Attribute}-declared field — proving snapshot-copy fix and
 * hook-chain glue compose correctly: the mutation happens strictly AFTER the pre-hook snapshot is read
 * (the "old" the entity-level hook receives), so it must never leak backwards into "old", and it must be
 * visible to any comparison against "old" performed downstream in the SAME chained call (see {@code
 * SnapshotMutatingEntity#onEntityUpdate}, {@code private}, inaccessible from here).
 */
@TableSuperclass
public class SnapshotMutatingDonor {

    @Attribute(type = ColumnType.STRING)
    String stamp;

    @BeforeUpdate
    private void onDonorUpdate(SnapshotMutatingDonor old) {
        stamp = "donor-touched";
    }
}

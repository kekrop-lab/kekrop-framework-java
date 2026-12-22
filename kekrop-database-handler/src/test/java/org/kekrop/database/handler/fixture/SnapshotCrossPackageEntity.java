package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.handler.fixture.other.SnapshotCrossPackageDonor;

/**
 * (defect fix): the {@code @Table} half of the cross-package snapshot-chain fixture
 * pair — see {@link SnapshotCrossPackageDonor}'s Javadoc for the full rationale. Declares a trivial
 * {@code @BeforeUpdate} hook only to trigger generation of the typed snapshot-copy machinery; this
 * fixture's own oracle is the generated cross-package donor-chain call itself, exercised (not merely
 * verified) by the driving test.
 */
@Table
public class SnapshotCrossPackageEntity extends SnapshotCrossPackageDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String entityLabel;

    @BeforeUpdate
    private void onUpdate(SnapshotCrossPackageEntity old) {
        // Intentionally empty — see this class's own Javadoc.
    }
}

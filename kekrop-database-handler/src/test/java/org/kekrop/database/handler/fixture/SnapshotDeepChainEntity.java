package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * (defect fix): the THREE-LEVEL chain fixture — a {@link Table @Table} entity
 * extending {@link SnapshotDeepChainMiddleDonor}, which in turn extends {@link
 * SnapshotDeepChainBaseDonor}. Declares a trivial {@code @BeforeUpdate} hook only to trigger generation
 * of the typed snapshot-copy machinery; this fixture's own oracle is the generated snapshot-copy chain
 * itself, read back via reflection by the driving test, not this hook's own body.
 */
@Table
public class SnapshotDeepChainEntity extends SnapshotDeepChainMiddleDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String entityLabel;

    @BeforeUpdate
    private void onUpdate(SnapshotDeepChainEntity old) {
        // Intentionally empty — see this class's own Javadoc.
    }
}

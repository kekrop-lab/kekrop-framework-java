package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Execution fixture: a SECOND, otherwise-unrelated {@code @Table} entity sharing
 * {@link SnapshotChainDonor} with {@link SnapshotChainEntity} — proving the generated snapshot-copy
 * machinery is per-INSTANCE, not accidentally shared/static: two independently-instantiated entities of
 * two different classes extending the same donor must each carry their own, independent snapshot state.
 */
@Table
public class SnapshotChainSecondEntity extends SnapshotChainDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String secondEntityLabel;

    @BeforeUpdate
    private void onUpdate(SnapshotChainSecondEntity old) {
        // Intentionally empty — this fixture's own oracle is the generated snapshot-copy chain
        // itself,
        // read back via reflection by the driving test.
    }
}

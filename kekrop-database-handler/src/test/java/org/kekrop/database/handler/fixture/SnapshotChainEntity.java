package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * (defect fix): the TWO-LEVEL chain fixture — a {@link Table @Table} entity whose
 * IMMEDIATE superclass is the {@link SnapshotChainDonor} donor. Declares its own {@code @BeforeUpdate}
 * hook to trigger generation of the typed snapshot-copy machinery ({@code kekropSnapshot}/{@code
 * kekropSnapshotValue}/{@code kekropRefreshSnapshot}), and reads the "old" parameter's DONOR-declared
 * field directly ({@link #onUpdate}) — proving the generated snapshot copy actually reaches the donor's
 * own field. Before the fix, {@code old.donorLabel} always read the Java default ({@code null}),
 * never the last-synchronised value, because the entity's own {@code kekropRefreshSnapshot} never called
 * into the donor chain at all.
 */
@Table
public class SnapshotChainEntity extends SnapshotChainDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String entityLabel;

    @SuppressWarnings("unused")
    private String lastOldDonorLabel;

    @BeforeUpdate
    private void onUpdate(SnapshotChainEntity old) {
        lastOldDonorLabel = old.donorLabel;
    }
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Execution fixture: the {@code @Table} entity at the bottom of a FOUR-level
 * donor chain ({@code SnapshotQuadChainEntity -> SnapshotQuadChainLowerMiddleDonor ->
 * SnapshotQuadChainUpperMiddleDonor -> SnapshotQuadChainTopDonor}) — the copy-and-cascade path this
 * fix builds must reach all THREE donor hops, not merely the two the
 * three-level fixture exercised.
 */
@Table
public class SnapshotQuadChainEntity extends SnapshotQuadChainLowerMiddleDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String entityLabel;

    @BeforeUpdate
    private void onUpdate(SnapshotQuadChainEntity old) {
        // Intentionally empty — this fixture's own oracle is the generated snapshot-copy chain
        // itself,
        // read back via reflection by the driving test (mirrors SnapshotDeepChainEntity's own
        // precedent).
    }
}

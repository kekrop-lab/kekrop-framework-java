package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Execution fixture: the TOP donor of a FOUR-level snapshot chain — one hop
 * deeper than {@link SnapshotDeepChainBaseDonor}'s three-level fixture — proving the {@code
 * kekropCopySnapshotFields} chain cascades correctly through THREE {@code super} hops, not merely two.
 */
@TableSuperclass
public class SnapshotQuadChainTopDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String topLabel;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * (defect fix): the MIDDLE donor of the three-level snapshot-chain fixture — its own
 * generated {@code kekropCopySnapshotFields} must chain into {@link SnapshotDeepChainBaseDonor}'s own via
 * {@code super} FIRST, then contribute {@link #middleLabel} itself.
 */
@TableSuperclass
public class SnapshotDeepChainMiddleDonor extends SnapshotDeepChainBaseDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String middleLabel;
}

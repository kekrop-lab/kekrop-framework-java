package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Execution fixture: the third-from-top link of the four-level snapshot chain,
 * the immediate superclass of {@link SnapshotQuadChainEntity} — see {@link SnapshotQuadChainTopDonor}'s
 * Javadoc.
 */
@TableSuperclass
public class SnapshotQuadChainLowerMiddleDonor extends SnapshotQuadChainUpperMiddleDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String lowerLabel;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Execution fixture: the second-from-top link of the four-level snapshot chain
 * — see {@link SnapshotQuadChainTopDonor}'s Javadoc.
 */
@TableSuperclass
public class SnapshotQuadChainUpperMiddleDonor extends SnapshotQuadChainTopDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String upperLabel;
}

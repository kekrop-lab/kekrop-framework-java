package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * (defect fix): the TOP donor of the three-level snapshot-chain fixture ({@link
 * SnapshotDeepChainMiddleDonor} -&gt; {@link SnapshotDeepChainEntity}) — proves the snapshot-copy chain
 * cascades through TWO donor hops, not just one.
 */
@TableSuperclass
public class SnapshotDeepChainBaseDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String baseLabel;
}

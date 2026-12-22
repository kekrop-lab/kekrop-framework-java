package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * (defect fix): a minimal {@link TableSuperclass @TableSuperclass} donor carrying
 * one own {@code @Attribute} field, used as the TOP of the two-level snapshot-chain fixture ({@link
 * SnapshotChainEntity}).
 * <p>
 * {@link #donorLabel} is deliberately package-private (not {@code private}, unlike every other donor
 * fixture in this suite) so {@link SnapshotChainEntity}'s own {@code @BeforeUpdate} hook can read the
 * "old" parameter's inherited donor field directly, in Java source — proving that "a
 * {@code @BeforeUpdate} hook observes the donor-contributed attribute's previous value" requirement
 * without a second reflection hop.
 */
@TableSuperclass
public class SnapshotChainDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    String donorLabel;
}

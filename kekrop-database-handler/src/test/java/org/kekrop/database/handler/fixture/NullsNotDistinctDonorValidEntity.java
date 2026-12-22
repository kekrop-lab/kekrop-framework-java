package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity under {@link NullsNotDistinctDonorValidDonor}, declaring no index of its own:
 * its baked metadata must carry the donor's flagged unique index with the flag.
 */
@Table
public class NullsNotDistinctDonorValidEntity extends NullsNotDistinctDonorValidDonor
        implements KekropEntity {}

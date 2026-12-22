package org.kekrop.database.handler.fixture;

import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity whose {@link Index @Index} names a column
 * ({@code ghost}) present NOWHERE in the visible chain — neither this entity's own fields nor {@link
 * IndexOnDonorColumnDonor}'s ({@code code}). Must still fail the build with the widened existence-check
 * message, proving the widening did not turn the check into a no-op.
 */
@Table(indexes = {@Index(columns = "ghost")})
public class IndexGhostColumnAcrossChainEntity extends IndexOnDonorColumnDonor
        implements KekropEntity {}

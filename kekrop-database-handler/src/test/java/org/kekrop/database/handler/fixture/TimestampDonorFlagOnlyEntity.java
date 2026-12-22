package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A plain {@code @Table} entity (both flags at their own default, {@code false})
 * extending {@link TimestampDonorFlagOnlyDonor} — donor ON, subclass OFF. The entity's EFFECTIVE {@code
 * createdAt} flag must resolve to {@code true} via monotone OR up the chain, even though the entity's
 * own {@code @Table} annotation never sets it.
 */
@Table
public class TimestampDonorFlagOnlyEntity extends TimestampDonorFlagOnlyDonor
        implements KekropEntity {}

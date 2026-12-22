package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A plain {@code @Table} entity (own {@code externalId} at its default,
 * {@code false}) extending {@link ExternalIdDonorFlagOnlyDonor} — donor ON, subclass OFF. The entity's
 * EFFECTIVE {@code externalId} flag must resolve to {@code true} via monotone OR up the chain, even
 * though the entity's own {@code @Table} annotation never sets it (mirroring
 * {@code TimestampDonorFlagOnlyEntity}).
 */
@Table
public class ExternalIdDonorFlagOnlyEntity extends ExternalIdDonorFlagOnlyDonor
        implements KekropEntity {}

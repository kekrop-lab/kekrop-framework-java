package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * regression fixture: a plain {@code @Table} entity (both flags at their own
 * default, {@code false}) extending {@link TimestampDonorFlagAndFieldCollisionDonor}, whose OWN {@code
 * createdAt = true} flag AND colliding {@code created_at}-named field both live on the donor. This
 * entity's build must still reject the collision — the reserved-name ban follows the EFFECTIVE
 * (OR-resolved) flag, not the entity's own annotation alone.
 */
@Table
public class TimestampDonorFlagAndFieldCollisionEntity
        extends TimestampDonorFlagAndFieldCollisionDonor implements KekropEntity {}

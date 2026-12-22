package org.kekrop.database.handler.fixture;

import java.time.Instant;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * regression fixture: a plain {@code @Table} entity (its OWN {@code createdAt}
 * flag left at its default, {@code false}) that declares its OWN {@code @Attribute} field resolving to
 * the logical name {@code created_at}, while its donor ({@link TimestampDonorFlagOnlyDonor}) sets {@code
 * createdAt = true}. Unlike {@link TimestampDonorFlagAndFieldCollisionEntity} (a donor-contributed field
 * colliding with a donor-set flag), this pins the OTHER call site — the entity's OWN field, checked by
 * {@code validateAttribute} — against the EFFECTIVE (OR-resolved) flag rather than the entity's own
 * annotation alone.
 */
@Table
public class TimestampEntityOwnFieldCollidesWithDonorFlagEntity extends TimestampDonorFlagOnlyDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TIMESTAMP)
    private Instant createdAt;
}

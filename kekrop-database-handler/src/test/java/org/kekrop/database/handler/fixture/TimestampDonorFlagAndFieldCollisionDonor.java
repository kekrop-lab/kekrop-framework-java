package org.kekrop.database.handler.fixture;

import java.time.Instant;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * regression fixture: a {@code @TableSuperclass(createdAt = true)} donor that
 * ALSO declares its own {@code @Attribute} field resolving to the logical name {@code created_at}
 * ({@code Instant createdAt}, default naming) — the donor-side mirror of {@code
 * TableHandlerTimestampEngineIntegrationTest}'s own {@code DonorCreatedAtNameCollisionEntity},
 * except here the flag that reserves the name is the DONOR's own, not the subject entity's. Pins that the
 * effective-flag reserved-name check reaches a donor-contributed field even when the ENTITY
 * it ends up on sets no flag of its own.
 */
@TableSuperclass(createdAt = true)
public class TimestampDonorFlagAndFieldCollisionDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TIMESTAMP)
    private Instant createdAt;
}

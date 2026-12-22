package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@code @Table(createdAt = true)} entity extending {@link
 * TimestampNeitherFlagDonor} (its own flags both left at their default) — donor OFF, subclass ON, the
 * third flag combination. Proves the entity's OWN flag still resolves correctly with a (flag-off) donor
 * present in the chain.
 */
@Table(createdAt = true)
public class TimestampSubclassFlagOnlyEntity extends TimestampNeitherFlagDonor
        implements KekropEntity {}

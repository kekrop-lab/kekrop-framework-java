package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A plain {@code @Table} entity (both flags at their own default) extending
 * {@link TimestampMiddlePlainDonor}, whose OWN superclass ({@link TimestampGrandparentFlagDonor}) sets
 * {@code updatedAt = true} — TWO hops above this entity, past a middle donor contributing neither flag.
 * The entity's EFFECTIVE {@code updatedAt} flag must still resolve to {@code true}.
 */
@Table
public class TimestampThreeLevelChainEntity extends TimestampMiddlePlainDonor
        implements KekropEntity {}

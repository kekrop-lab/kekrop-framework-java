package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@code @Table(createdAt = true)} entity extending {@link
 * TimestampDonorFlagOnlyDonor} (which ALSO sets {@code createdAt = true}) — donor ON, subclass ON, the
 * redundant-OR combination. A subclass switching on a flag its donor already turned on must not generate
 * anything doubled — still exactly one hidden field/writer/{@code AttributeMeta} entry.
 */
@Table(createdAt = true)
public class TimestampDonorAndSubclassBothOnEntity extends TimestampDonorFlagOnlyDonor
        implements KekropEntity {}

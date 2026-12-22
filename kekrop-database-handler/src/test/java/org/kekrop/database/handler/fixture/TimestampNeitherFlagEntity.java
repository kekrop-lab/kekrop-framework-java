package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A plain {@code @Table} entity (both flags at their own default) extending
 * {@link TimestampNeitherFlagDonor} (also both flags at their own default) — donor OFF, subclass OFF, the
 * fourth flag combination. Must generate byte-for-byte the same member set as an entity with no donor at
 * all (see {@code TableHandlerTimestampEngineIntegrationTest}'s own off/off case) — a donor's mere
 * presence in the chain must not, by itself, opt anything in.
 */
@Table
public class TimestampNeitherFlagEntity extends TimestampNeitherFlagDonor implements KekropEntity {}

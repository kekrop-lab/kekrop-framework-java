package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@code @Table} entity binding {@link RpEntryBase}'s parameter to itself (the CRTP shape). */
@Table
public class RpRaceEntry extends RpEntryBase<RpRaceEntry> implements KekropEntity {}

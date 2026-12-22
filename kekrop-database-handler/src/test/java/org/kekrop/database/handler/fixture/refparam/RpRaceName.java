package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Direct binding: {@code entryId} and {@code parentId} reference {@link RpRaceEntry}'s table. */
@Table
public class RpRaceName extends RpNameBase<RpRaceEntry> implements KekropEntity {}

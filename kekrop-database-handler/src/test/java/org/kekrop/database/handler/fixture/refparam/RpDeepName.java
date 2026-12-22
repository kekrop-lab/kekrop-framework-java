package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Pass-through chain: entity, {@link RpNameMid}, {@link RpNameBase}; binds {@link RpRaceEntry}. */
@Table
public class RpDeepName extends RpNameMid<RpRaceEntry> implements KekropEntity {}

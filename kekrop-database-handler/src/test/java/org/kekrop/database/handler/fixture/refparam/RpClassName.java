package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Same donor as {@link RpRaceName}, a different binding: the references go to {@link RpClassEntry}. */
@Table
public class RpClassName extends RpNameBase<RpClassEntry> implements KekropEntity {}

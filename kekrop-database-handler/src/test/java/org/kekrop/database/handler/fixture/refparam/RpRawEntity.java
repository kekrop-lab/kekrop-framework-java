package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Error: the chain reaches the donor through a raw supertype. */
@Table
@SuppressWarnings("rawtypes")
public class RpRawEntity extends RpNameBase implements KekropEntity {}

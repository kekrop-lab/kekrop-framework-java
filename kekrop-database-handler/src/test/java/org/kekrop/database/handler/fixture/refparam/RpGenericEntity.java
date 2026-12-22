package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Error: the substituted argument is still a type variable. */
@Table
public class RpGenericEntity<T> extends RpNameBase<T> implements KekropEntity {}

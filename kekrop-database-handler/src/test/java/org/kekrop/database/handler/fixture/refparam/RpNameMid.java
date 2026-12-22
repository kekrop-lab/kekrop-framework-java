package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.TableSuperclass;

/** Intermediate donor passing its own parameter {@code X} on to {@link RpNameBase}. */
@TableSuperclass
public abstract class RpNameMid<X> extends RpNameBase<X> {}

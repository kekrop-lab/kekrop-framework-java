package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Error: the substituted argument {@link RpPlainTarget} is not a {@code @Table} class. */
@Table
public class RpNotTableEntity extends RpNameBase<RpPlainTarget> implements KekropEntity {}

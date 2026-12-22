package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** Extends {@link RpEmptyParameterDonor}; its {@code plainId} must bake no reference. */
@Table
public class RpEmptyParameterEntity extends RpEmptyParameterDonor implements KekropEntity {}

package org.kekrop.database.handler.fixture.refparam;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A correctly parameterized {@code @Table} subclass of {@link RpUnknownParameterDonor}, whose own
 * violation (an unknown parameter name) belongs to the donor's build and must never be re-reported here.
 * The name starts with {@code RpA} on purpose: the engine fails the run at the first violating class, and
 * this one must be processed before the donor for its own build to be observable.
 */
@Table
public class RpAUnknownParameterEntity extends RpUnknownParameterDonor<RpRaceEntry>
        implements KekropEntity {}

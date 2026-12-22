package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** An entity under {@link EnumDonor}: its {@code kekropFromRow} must hydrate the donor's enum field. */
@Table
public class EnumDonorEntity extends EnumDonor implements KekropEntity {}

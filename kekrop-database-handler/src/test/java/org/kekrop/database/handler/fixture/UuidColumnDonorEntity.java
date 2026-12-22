package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@link Table @Table} entity under {@link UuidColumnDonor}: the donated UUID column lands on its table. */
@Table
public class UuidColumnDonorEntity extends UuidColumnDonor implements KekropEntity {}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@link Table @Table} entity under {@link UuidIndexDonor}, declaring no index of its own. */
@Table
public class UuidIndexDonorEntity extends UuidIndexDonor implements KekropEntity {}

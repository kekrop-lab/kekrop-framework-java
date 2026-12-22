package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity under {@link TrgmIndexDonorValidDonor}, declaring no index of its own: its
 * baked metadata must carry the donor's GIN index with its method and TRGM_OPS operator class.
 */
@Table
public class TrgmIndexDonorValidEntity extends TrgmIndexDonorValidDonor implements KekropEntity {}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@link Table @Table} entity under {@link BytesColumnDonor}: the donated BYTES column lands on its table. */
@Table
public class BytesColumnDonorEntity extends BytesColumnDonor implements KekropEntity {}

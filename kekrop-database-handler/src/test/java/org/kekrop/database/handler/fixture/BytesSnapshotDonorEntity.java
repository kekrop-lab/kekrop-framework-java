package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@link Table @Table} entity under {@link BytesSnapshotDonor} with a {@code BYTES} attribute of its own. */
@Table
public class BytesSnapshotDonorEntity extends BytesSnapshotDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private byte[] ownData;

    /** Declares the hook that makes the snapshot machinery exist. */
    @BeforeUpdate
    private void onUpdate(BytesSnapshotDonorEntity old) {}
}

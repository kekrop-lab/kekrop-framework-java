package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** An entity with a nullable and a limited {@code BYTES} attribute next to a text one, for the snapshot copy. */
@Table
public class BytesSnapshotEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private byte[] data;

    /** Declares the hook that makes the snapshot machinery exist. */
    @BeforeUpdate
    private void onUpdate(BytesSnapshotEntity old) {}
}

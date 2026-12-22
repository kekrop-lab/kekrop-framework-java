package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A composite index one of whose columns is a {@code BYTES} column. */
@Table(indexes = {@Index(columns = {"label", "data"})})
public class BytesCompositeIndexEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private byte[] data;
}

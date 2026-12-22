package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A GIN index over a {@code BYTES} column. */
@Table(indexes = {@Index(columns = "data", method = IndexMethod.GIN)})
public class BytesGinIndexEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private byte[] data;
}

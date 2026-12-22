package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A {@code BYTES} attribute declaring {@code references}, which must be a {@code LONG}. */
@Table
public class BytesReferencesEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, references = OwnerEntity.class)
    private byte[] ownerRef;
}

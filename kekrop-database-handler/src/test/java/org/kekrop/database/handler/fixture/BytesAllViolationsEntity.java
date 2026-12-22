package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** One BYTES violation of each build-time kind (limit, references, index) on separate attributes. */
@Table(indexes = {@Index(columns = "indexed")})
public class BytesAllViolationsEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, length = 0)
    private byte[] badLimit;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, references = OwnerEntity.class)
    private byte[] badReference;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES)
    private byte[] indexed;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A unique GIN index over a JSONB column: the build must fail (PostgreSQL GIN has no uniqueness).
 */
@Table(indexes = {@Index(columns = "doc", method = IndexMethod.GIN, unique = true)})
public class GinIndexUniqueEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

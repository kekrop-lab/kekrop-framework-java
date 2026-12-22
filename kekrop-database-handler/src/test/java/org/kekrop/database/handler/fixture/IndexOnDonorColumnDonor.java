package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * A minimal {@link TableSuperclass @TableSuperclass} donor contributing one
 * {@code @Attribute} field ({@code code}) that {@link IndexOnDonorColumnEntity} indexes via {@code
 * @Index.columns} — the fixture proving the existence check accepts a donor-contributed column rather
 * than only this entity's own declared fields.
 */
@TableSuperclass
public class IndexOnDonorColumnDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "code")
    private String code;
}

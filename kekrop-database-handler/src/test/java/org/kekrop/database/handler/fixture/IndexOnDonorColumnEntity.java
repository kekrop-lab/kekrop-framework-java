package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity whose IMMEDIATE superclass is the {@link
 * IndexOnDonorColumnDonor} donor, declaring a unique {@link Index @Index} over the donor-contributed
 * {@code code} column — the {@code @Index.columns} existence check must accept a column visible
 * through the {@code @TableSuperclass} chain, not only this entity's own declared {@code @Attribute}
 * fields.
 */
@Table(indexes = {@Index(columns = "code", unique = true)})
public class IndexOnDonorColumnEntity extends IndexOnDonorColumnDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

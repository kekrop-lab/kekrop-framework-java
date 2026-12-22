package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Three-level chain: the MIDDLE {@link TableSuperclass @TableSuperclass}
 * donor, itself extending {@link IndexThreeLevelGrandparentDonor} — the hop the {@code
 * @Index.columns} existence check must see past to reach the grandparent's {@code code} column.
 */
@TableSuperclass
public class IndexThreeLevelParentDonor extends IndexThreeLevelGrandparentDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "note")
    private String note;
}

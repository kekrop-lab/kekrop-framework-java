package org.kekrop.database.handler.fixture;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * "hooks plus attributes together": this donor contributes BOTH an
 * {@code @Attribute} field it declares itself AND an {@code @BeforeInsert} hook that stamps that SAME
 * field, on the donor's own generated members. Proves the donor's own hook-glue call and its own
 * attribute-chain members operate on the SAME instance state, and that the stamped value is reachable
 * through the generated {@code kekropAttributeValue} read chain — the same door the write path (a real
 * {@code save}) walks through to reach the persisted row.
 */
@TableSuperclass
public class AttributeStampingHookDonor {

    @Attribute(type = ColumnType.STRING, length = 50)
    private @Nullable String stampedBy;

    @BeforeInsert
    private void stamp() {
        stampedBy = "donor-hook";
    }
}

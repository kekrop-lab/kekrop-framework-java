package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/**
 * Probe: ordering/determinism of the merged index list. The MIDDLE donor of a
 * three-level chain, extending {@link IndexDonorDeclaredOrderingGrandparentDonor} and declaring its OWN
 * {@code @Index} ({@code col_c}) — must be materialized AFTER the grandparent's own two, and BEFORE the
 * leaf entity's own, in {@link IndexDonorDeclaredOrderingEntity}'s baked {@code TableMeta.indexes}.
 */
@TableSuperclass(indexes = {@Index(columns = "col_c")})
public class IndexDonorDeclaredOrderingParentDonor
        extends IndexDonorDeclaredOrderingGrandparentDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "col_c")
    private String colC;
}

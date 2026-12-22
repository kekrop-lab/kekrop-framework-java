package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/**
 * Probe: ordering/determinism of the merged index list. The TOP donor of a
 * three-level chain, declaring TWO of its own {@code @Index} entries in a fixed array order ({@code colA}
 * then {@code colB}) — {@link IndexDonorDeclaredOrderingEntity}'s baked {@code TableMeta.indexes} must
 * preserve this declared order, first among the whole merged list.
 */
@TableSuperclass(indexes = {@Index(columns = "col_a"), @Index(columns = "col_b")})
public class IndexDonorDeclaredOrderingGrandparentDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "col_a")
    private String colA;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "col_b")
    private String colB;
}

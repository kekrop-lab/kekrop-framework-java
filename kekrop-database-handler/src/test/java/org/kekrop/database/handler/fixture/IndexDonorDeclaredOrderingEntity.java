package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Probe: ordering/determinism of the merged index list. A {@code @Table}
 * entity two hops below {@link IndexDonorDeclaredOrderingGrandparentDonor} (through
 * {@link IndexDonorDeclaredOrderingParentDonor}), ALSO declaring its own {@code @Index} ({@code col_d}).
 * The expected merge order in the baked {@code TableMeta.indexes} is top-down-donor-chain-then-own:
 * {@code col_a}, {@code col_b} (grandparent, declared order), {@code col_c} (parent), {@code col_d}
 * (this entity's own) — never reordered, e.g. alphabetically or by some other incidental collection
 * order.
 */
@Table(indexes = {@Index(columns = "col_d")})
public class IndexDonorDeclaredOrderingEntity extends IndexDonorDeclaredOrderingParentDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "col_d")
    private String colD;
}

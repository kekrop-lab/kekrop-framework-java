package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * — redeclaration probe: a {@code @Table} entity extending {@link
 * IndexDonorDeclaredTwoLevelDonor} and ALSO declaring, on its own {@link Table#indexes}, an {@link
 * Index @Index} with the EXACT SAME definition ({@code columns = "code"}, {@code unique = true}, the
 * default {@code where = ""}) the donor already contributes. Since {@code @Index} carries no name and
 * identity is by definition, the entity's effective index set — the union of the
 * donor chain's and its own — must collapse this pair to exactly ONE {@code IndexMeta}, not two.
 */
@Table(indexes = {@Index(columns = "code", unique = true)})
public class IndexDonorDeclaredRedeclareEntity extends IndexDonorDeclaredTwoLevelDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/**
 * — two-level chain: a {@link TableSuperclass @TableSuperclass} donor that DECLARES
 * its own unique {@link Index @Index} over its own contributed column ({@code code}), via {@link
 * TableSuperclass#indexes}. {@link IndexDonorDeclaredTwoLevelEntity} extends it directly (one hop) and
 * must materialize this SAME index on its own table — the donor half of "the entity's effective
 * index set is the union, by definition, of the chain's and its own" design. Also the shared donor of the
 * sibling-entities test ({@link IndexDonorDeclaredSiblingEntityA}/{@link IndexDonorDeclaredSiblingEntityB})
 * and the base fixture the redeclaration test ({@code IndexDonorDeclaredRedeclareEntity}) extends.
 */
@TableSuperclass(indexes = {@Index(columns = "code", unique = true)})
public class IndexDonorDeclaredTwoLevelDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "code")
    private String code;
}

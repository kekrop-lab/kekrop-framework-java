package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/**
 * — three-level chain: the TOP {@link TableSuperclass @TableSuperclass} donor,
 * declaring its own {@link Index @Index} over its own contributed column ({@code code}). {@link
 * IndexDonorDeclaredThreeLevelEntity} sits TWO hops below it (through {@link
 * IndexDonorDeclaredThreeLevelParentDonor}) and must still materialize this index on its own table —
 * proving {@code TableHandler.collectDonorChainIndexInfos} walks past an intervening donor that
 * contributes no index of its own, exactly like the attribute-chain walk it mirrors.
 */
@TableSuperclass(indexes = {@Index(columns = "code")})
public class IndexDonorDeclaredThreeLevelGrandparentDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "code")
    private String code;
}

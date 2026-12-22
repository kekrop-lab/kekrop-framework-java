package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * — three-level chain: the MIDDLE {@link TableSuperclass @TableSuperclass} donor,
 * extending {@link IndexDonorDeclaredThreeLevelGrandparentDonor} and declaring NO index of its own — the
 * hop {@code TableHandler.collectDonorChainIndexInfos} must see past to reach the grandparent's index.
 */
@TableSuperclass
public class IndexDonorDeclaredThreeLevelParentDonor
        extends IndexDonorDeclaredThreeLevelGrandparentDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "note")
    private String note;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Three-level chain: the TOP {@link TableSuperclass @TableSuperclass} donor,
 * contributing the {@code code} column that {@link IndexThreeLevelEntity} indexes two hops away.
 */
@TableSuperclass
public class IndexThreeLevelGrandparentDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "code")
    private String code;
}

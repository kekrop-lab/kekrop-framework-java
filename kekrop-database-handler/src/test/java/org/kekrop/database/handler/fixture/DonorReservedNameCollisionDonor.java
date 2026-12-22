package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * validation 4: a {@link TableSuperclass @TableSuperclass} donor declaring a
 * plain field literally named {@code kekropId} — colliding with the reserved {@code kekrop}-prefixed
 * generated member name set ({@code TableHandler.RESERVED_MEMBER_NAMES}), which applies
 * "to a @TableSuperclass class exactly as it does to an entity" (the reserved-name
 * check, extended donor-side).
 */
@TableSuperclass
public class DonorReservedNameCollisionDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    private Long kekropId;
}

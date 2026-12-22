package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity that is otherwise fully valid but additionally declares a plain field
 * named {@code kekropId} — colliding with the private {@code Long kekropId} backing field {@code
 * TableHandler} generates — the reserved-name validation: a
 * user-declared member colliding with a reserved {@code kekrop}-prefixed generated member name must fail
 * the build, addressed by this entity's class name and the colliding member's name.
 */
@Table
public class KekropPrefixCollisionEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    private Long kekropId;
}

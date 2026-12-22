package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Fixture (shadowing/name-resolution adversarial probe): a donor declaring a
 * {@code private} field named {@code value}, with NO explicit {@code @Attribute.name} override — its
 * logical name resolves to the plain snake_case default, {@code "value"}. Extended by both {@link
 * ShadowingOverrideEntity} (a distinct Java field of the SAME name, given an explicit override — legal
 * Java shadowing, distinct fields, distinct columns) and {@link ShadowingCollisionEntity} (the same
 * shape with NO override — the two logical names collide).
 */
@TableSuperclass
public class ShadowingDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String value;
}

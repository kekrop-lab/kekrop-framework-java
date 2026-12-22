package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Container for {@link NestedEntity}, a STATIC nested {@link Table @Table} entity — the
 * nested-class validation: a nested class's binary name carries a
 * {@code '$'} (here, {@code "NestedEntityContainer$NestedEntity"}), which cannot derive a valid SQL
 * table identifier. {@code NestedEntity} is STATIC, not inner, so the 7a no-arg-constructor check does
 * not already reject it for an unrelated reason — a NON-static nested class carries an implicit
 * enclosing-instance constructor parameter, which 7a alone would already catch; only a static nested
 * class needs 7e to close the gap.
 */
public final class NestedEntityContainer {

    private NestedEntityContainer() {}

    /** The actual nested-class fixture — see the enclosing class's Javadoc. */
    @Table
    public static class NestedEntity implements KekropEntity {

        @SuppressWarnings("unused")
        @Attribute(type = ColumnType.STRING)
        private String name;
    }
}

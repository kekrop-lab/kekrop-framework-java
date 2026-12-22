package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture (shadowing/name-resolution adversarial probe): declares its own
 * field named {@code value} — the exact same Java name as {@link ShadowingDonor}'s own {@code private}
 * field — legal Java shadowing (two distinct fields, different declaring classes, different types).
 * An explicit {@code @Attribute(name = "value_override")} keeps its own logical name distinct from the
 * donor's default-derived {@code "value"}, so this shape is fully valid: each field must still map to
 * its OWN column, on its OWN declaring class, with no mix-up between the two.
 */
@Table
public class ShadowingOverrideEntity extends ShadowingDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, name = "value_override")
    private Long value;
}

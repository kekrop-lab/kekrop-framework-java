package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture (shadowing/name-resolution adversarial probe): the negative
 * counterpart of {@link ShadowingOverrideEntity} — the same Java field name ({@code value}) shadowing
 * {@link ShadowingDonor}'s own field, but with NO explicit override, so BOTH resolve to the identical
 * default-derived logical name {@code "value"}. The visible-chain duplicate-name check (validation 3)
 * must fire here exactly as it does for two differently-named fields that happen to collide — shadowing
 * must not let one silently win over the other.
 */
@Table
public class ShadowingCollisionEntity extends ShadowingDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG)
    private Long value;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture: the index view of {@link ShadowingOverrideEntity} — a
 * subclass declaring its OWN field named {@code value} (the exact same Java name as {@link
 * ShadowingDonor}'s own field), shadowing it in the Java sense while resolving to a DISTINCT logical name
 * via an explicit override. A two-column {@link Index @Index} spans BOTH: {@link ShadowingDonor}'s own
 * {@code value} column (reached past the Java-level shadow) and this entity's own {@code
 * value_shadowed_override} column — proving the existence check resolves each name against its actual
 * chain-wide logical identity rather than being confused by the duplicate Java field name the two
 * classes happen to share.
 */
@Table(indexes = {@Index(columns = {"value", "value_shadowed_override"})})
public class IndexOverShadowingChainEntity extends ShadowingDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, name = "value_shadowed_override")
    private Long value;
}

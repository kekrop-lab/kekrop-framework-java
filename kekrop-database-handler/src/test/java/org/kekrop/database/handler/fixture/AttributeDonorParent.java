package org.kekrop.database.handler.fixture;

import java.time.Instant;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * The MIDDLE link of the three-level chain: a
 * {@link TableSuperclass @TableSuperclass} donor whose own IMMEDIATE superclass is ANOTHER donor ({@link AttributeDonorBase}).
 * Its own woven {@code kekropHydrateAttributes}/{@code kekropAttributeValue} must chain into {@link
 * AttributeDonorBase}'s via {@code super} before adding its own {@code updatedAt} field.
 */
@TableSuperclass
public class AttributeDonorParent extends AttributeDonorBase {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TIMESTAMP)
    private Instant updatedAt;
}

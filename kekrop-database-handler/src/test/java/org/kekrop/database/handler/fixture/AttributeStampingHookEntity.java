package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * See {@link AttributeStampingHookDonor}'s Javadoc. This entity declares
 * its own, unrelated attribute and no hook of its own, so the donor's own {@code @BeforeInsert} is the
 * ONLY hook in the visible chain, reached purely through the entity's own relay-only generated
 * {@code kekropBeforeInsert}.
 */
@Table
public class AttributeStampingHookEntity extends AttributeStampingHookDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, length = 50)
    private String name = "unset";
}

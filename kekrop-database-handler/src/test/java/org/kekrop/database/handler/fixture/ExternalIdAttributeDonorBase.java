package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * A minimal, fully valid {@link TableSuperclass @TableSuperclass} donor: one
 * {@code private} {@code @Attribute} field ({@code externalId}, logical name {@code external_id}), no
 * superclass of its own. Mirrors {@code AttributeDonorBase}'s own shape, one column over — used to prove
 * the reserved-name ban reaches a donor-contributed {@code external_id} name, not only the entity's own
 * declared fields.
 */
@TableSuperclass
public class ExternalIdAttributeDonorBase {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String externalId;
}

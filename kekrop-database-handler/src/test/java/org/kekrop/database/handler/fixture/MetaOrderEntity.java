package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * An entity under {@link MetaOrderDonor} with all three framework-owned flags on, an attribute and an
 * index of its own, and a reference onto {@link RichMappingReferencedEntity}: the baked attribute order
 * is donor chain, own, {@code version}, {@code created_at}, {@code updated_at}, {@code external_id}; the
 * index order is donor, own, then the {@code external_id} unique index (DATABASE-HANDLER-META-7).
 */
@Table(
        createdAt = true,
        updatedAt = true,
        externalId = true,
        indexes = {@Index(columns = {"own_field"})})
public class MetaOrderEntity extends MetaOrderDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String ownField;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, references = RichMappingReferencedEntity.class)
    private Long ownerId;
}

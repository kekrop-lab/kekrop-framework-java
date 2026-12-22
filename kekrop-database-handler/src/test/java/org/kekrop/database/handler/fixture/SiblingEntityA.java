package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture (shared-donor adversarial probe): a {@code @Table} entity sharing
 * {@link AttributeDonorBase} with {@link SiblingEntityB} — TWO unrelated entities extending the SAME
 * donor within a single engine run, proving the donor is woven exactly once, by its own dispatch, and
 * both entities independently compose into it (design's "nothing needs idempotent weaving").
 */
@Table
public class SiblingEntityA extends AttributeDonorBase implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String labelA;
}

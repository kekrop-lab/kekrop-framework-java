package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture — aggregation probe: TWO independent violations of
 * DIFFERENT kinds on the SAME entity must both surface in ONE thrown exception, not just the first one
 * found. This entity carries: (1) its own field {@code value}, colliding with {@link ShadowingDonor}'s
 * own {@code value} (validation 3 — duplicate logical name across the visible chain), AND (2) an
 * {@code @Index} naming a column ({@code ghost_column}) absent from the whole chain.
 * The {@code @Index.columns} check was MOVED to run after the donor chain is collected —
 * exactly the kind of change that could accidentally make one check short-circuit or swallow the other's
 * violations if the shared {@code violations} list were not threaded through correctly.
 */
@Table(indexes = {@Index(columns = "ghost_column")})
public class IndexAndDuplicateNameAggregationEntity extends ShadowingDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG)
    private Long value;
}

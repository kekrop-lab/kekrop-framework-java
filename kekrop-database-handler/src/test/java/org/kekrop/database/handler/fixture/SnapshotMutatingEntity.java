package org.kekrop.database.handler.fixture;

import java.util.Set;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.core.KekropEntities;

/**
 * Execution fixture (x interplay): the {@code @Table} half of {@link
 * SnapshotMutatingDonor}. Its own {@code @BeforeUpdate} hook fires LAST in the chain (base-first firing
 * order) — strictly AFTER the donor's own hook has already mutated {@link
 * SnapshotMutatingDonor#stamp} on {@code this} — and records BOTH the "old" (pre-hook snapshot) value of
 * the donor-inherited field AND {@link KekropEntities#changedAttributes} computed at that exact point, so
 * the driving test can assert the two stay consistent with each other and with what actually happened.
 */
@Table
public class SnapshotMutatingEntity extends SnapshotMutatingDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String entityTag;

    @SuppressWarnings("unused")
    private String lastOldStamp;

    @SuppressWarnings("unused")
    private String stampAtHookTime;

    @SuppressWarnings("unused")
    private Set<String> lastChangedAttributes;

    @BeforeUpdate
    private void onEntityUpdate(SnapshotMutatingEntity old) {
        lastOldStamp = old.stamp;
        stampAtHookTime = this.stamp;
        lastChangedAttributes = KekropEntities.changedAttributes(old, this);
    }
}

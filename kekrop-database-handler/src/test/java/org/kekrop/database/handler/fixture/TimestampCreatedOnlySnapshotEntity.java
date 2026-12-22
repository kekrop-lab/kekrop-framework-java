package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Neighbourhood probe: a {@code @Table(createdAt = true)} entity (the {@code
 * updatedAt} flag left at its own default, {@code false}) that ALSO declares its own
 * {@code @BeforeUpdate} hook, unrelated to the timestamp column. The hook's sole purpose is triggering
 * generation of the typed snapshot-copy machinery ({@code kekropSnapshot}/{@code
 * kekropSnapshotValue}/{@code kekropRefreshSnapshot}); none of own single-flag fixtures
 * (e.g. {@link TimestampCreatedOnlyEntity}) declare one, so none of them exercise {@code
 * buildKekropRefreshSnapshot}'s fix with only ONE of the two guarded fields present — this
 * fixture closes that gap.
 */
@Table(createdAt = true)
public class TimestampCreatedOnlySnapshotEntity implements KekropEntity {

    @BeforeUpdate
    private void onUpdate(TimestampCreatedOnlySnapshotEntity old) {
        // Intentionally empty — its sole purpose is triggering the typed snapshot-copy machinery;
        // the
        // generated kekropRefreshSnapshot/kekropSnapshotValue pair is exercised directly via
        // reflection,
        // not through this hook's own body.
    }
}

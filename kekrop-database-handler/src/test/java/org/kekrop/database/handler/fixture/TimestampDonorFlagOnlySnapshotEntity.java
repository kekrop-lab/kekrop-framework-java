package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Neighbourhood probe: a plain {@code @Table} entity extending {@link
 * TimestampDonorFlagOnlyDonor} (a {@code @TableSuperclass(createdAt = true)} donor) that ALSO
 * declares its own {@code @BeforeUpdate} hook, unrelated to the timestamp columns. The hook's sole
 * purpose is triggering generation of the typed snapshot-copy machinery ({@code kekropSnapshot}/{@code
 * kekropSnapshotValue}/{@code kekropRefreshSnapshot} — {@code
 * org.kekrop.database.handler.TableHandler#generateHydrationMembers} (private, inaccessible from here)
 * only generates it when a
 * {@code @BeforeUpdate} hook is present anywhere in the visible chain); none of own donor-flag
 * fixtures declare one, so none of them exercise {@code buildKekropRefreshSnapshot}'s fix for a
 * DONOR-derived effective flag at all — this fixture closes that gap.
 */
@Table
public class TimestampDonorFlagOnlySnapshotEntity extends TimestampDonorFlagOnlyDonor
        implements KekropEntity {

    @BeforeUpdate
    private void onUpdate(TimestampDonorFlagOnlySnapshotEntity old) {
        // Intentionally empty — its sole purpose is triggering the typed snapshot-copy machinery;
        // the
        // generated kekropRefreshSnapshot/kekropSnapshotValue pair is exercised directly via
        // reflection,
        // not through this hook's own body.
    }
}

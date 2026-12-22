package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Neighbourhood probe: symmetric to {@link TimestampCreatedOnlySnapshotEntity},
 * with {@code @Table(updatedAt = true)} alone ({@code createdAt} left at its own default, {@code
 * false}) and its own {@code @BeforeUpdate} hook to trigger the typed snapshot-copy machinery.
 */
@Table(updatedAt = true)
public class TimestampUpdatedOnlySnapshotEntity implements KekropEntity {

    @BeforeUpdate
    private void onUpdate(TimestampUpdatedOnlySnapshotEntity old) {
        // Intentionally empty — see TimestampCreatedOnlySnapshotEntity's own Javadoc for why.
    }
}

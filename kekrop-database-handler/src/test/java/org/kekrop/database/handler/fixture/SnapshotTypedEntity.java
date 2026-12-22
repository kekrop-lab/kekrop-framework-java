package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Execution fixture: the {@code @Table} half of {@link SnapshotTypedDonor}'s
 * mixed-type snapshot-copy fixture — see that class's own Javadoc.
 */
@Table
public class SnapshotTypedEntity extends SnapshotTypedDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String entityLabel;

    @BeforeUpdate
    private void onUpdate(SnapshotTypedEntity old) {
        // Intentionally empty — this fixture's own oracle is the generated snapshot-copy chain
        // itself,
        // read back via reflection by the driving test.
    }
}

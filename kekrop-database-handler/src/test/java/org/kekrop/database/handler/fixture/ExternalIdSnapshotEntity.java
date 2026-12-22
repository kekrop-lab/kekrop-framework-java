package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * An external-id {@link Table @Table} entity with a {@code @BeforeUpdate} hook, so the generated typed
 * snapshot copy must carry the immutable external id too (fact DATABASE-HANDLER-SNAPSHOT-5).
 */
@Table(externalId = true)
public class ExternalIdSnapshotEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    @BeforeUpdate
    private void onUpdate(ExternalIdSnapshotEntity old) {
        // Presence of the hook is all this fixture needs: it switches the snapshot machinery on.
    }
}

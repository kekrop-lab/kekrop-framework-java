package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Overrides {@link PublicHookDonor#stamp} (same name, same
 * zero-argument descriptor, same package). The override must fire exactly once.
 */
@Table
public class PublicHookEntity extends PublicHookDonor implements KekropEntity {

    @Override
    @BeforeInsert
    public void stamp() {
        stampLog.add("entity");
    }
}

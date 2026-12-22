package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * See {@link SameNameBeforeUpdateDonor}'s Javadoc: this entity's own
 * {@code @BeforeUpdate} hook shares its exact method name ({@code onUpdate}) with the donor's own, but its
 * sole parameter is typed to THIS class, not the donor's — a different descriptor, so the two are
 * overloads, never an override, and both must fire.
 */
@Table
public class SameNameBeforeUpdateEntity extends SameNameBeforeUpdateDonor implements KekropEntity {

    @BeforeUpdate
    private void onUpdate(SameNameBeforeUpdateEntity old) {
        updateLog.add("entity");
    }
}

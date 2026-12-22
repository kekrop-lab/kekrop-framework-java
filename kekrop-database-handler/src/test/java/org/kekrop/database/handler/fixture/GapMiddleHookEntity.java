package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The BOTTOM ({@code @Table}) entity of {@link GapMiddleHookBaseDonor}'s
 * chain, with {@link GapMiddleHookMiddleDonor} (declaring no hook at all) sitting in between. Firing
 * {@code beforeInsert(entity)} must still observe the base donor's own marker BEFORE this entity's own —
 * the middle donor's relay-only glue must forward the chain call rather than swallow it.
 */
@Table
public class GapMiddleHookEntity extends GapMiddleHookMiddleDonor implements KekropEntity {

    @BeforeInsert
    private void onEntityInsert() {
        firedHooks.add("entity-insert");
    }
}

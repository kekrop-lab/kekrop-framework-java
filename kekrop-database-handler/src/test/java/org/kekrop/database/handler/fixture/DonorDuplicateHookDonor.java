package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * scope item 3: two {@code @BeforeInsert} methods declared on the SAME {@link
 * TableSuperclass @TableSuperclass} donor — a violation, unchanged (the rule narrows from
 * "per entity" to "per class", it does not relax the same-class case).
 */
@TableSuperclass
public class DonorDuplicateHookDonor {

    @BeforeInsert
    private void onInsertA() {
        // no-op — the discovery/validation loop is what this fixture exercises, not the body.
    }

    @BeforeInsert
    private void onInsertB() {
        // no-op — see onInsertA().
    }
}

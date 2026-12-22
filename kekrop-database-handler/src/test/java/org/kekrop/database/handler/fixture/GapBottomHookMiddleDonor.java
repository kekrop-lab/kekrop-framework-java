package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * The MIDDLE link of {@link GapBottomHookBaseDonor}'s chain, contributing
 * its own {@code @BeforeInsert} hook — the base donor's own marker must still land BEFORE this one's.
 */
@TableSuperclass
public class GapBottomHookMiddleDonor extends GapBottomHookBaseDonor {

    @BeforeInsert
    private void onMiddleInsert() {
        firedHooks.add("middle-insert");
    }
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeDelete;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.TableSuperclass;

/**
 * The MIDDLE link of the three-level hook-inheritance chain: a {@link
 * TableSuperclass @TableSuperclass} donor whose own immediate superclass is ANOTHER donor ({@link
 * HookChainBaseDonor}). Declares its own hook of each kind, contributing one more marker per kind to
 * {@link HookChainBaseDonor#firedHooks} — its own generated hook glue must chain into {@link
 * HookChainBaseDonor}'s via {@code super} FIRST, so the base donor's own marker always lands before this
 * one's.
 */
@TableSuperclass
public class HookChainMiddleDonor extends HookChainBaseDonor {

    @BeforeInsert
    private void onMiddleInsert() {
        firedHooks.add("middle-insert");
    }

    @BeforeUpdate
    private void onMiddleUpdate(HookChainMiddleDonor old) {
        firedHooks.add("middle-update");
    }

    @BeforeDelete
    private void onMiddleDelete() {
        firedHooks.add("middle-delete");
    }
}

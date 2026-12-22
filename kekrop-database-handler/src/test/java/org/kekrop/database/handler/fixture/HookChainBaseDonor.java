package org.kekrop.database.handler.fixture;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeDelete;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.TableSuperclass;

/**
 * The TOP of the three-level hook-inheritance chain:
 * {@code HookChainBaseDonor <- HookChainMiddleDonor <- HookChainEntity}. Declares all three hook kinds,
 * each appending its own marker to {@link #firedHooks} — a package-private, plain (unannotated,
 * uninherited-column) field every level in the chain shares and appends to, since all three classes
 * describe fields on the SAME runtime instance. Used to prove base-first firing order: this donor's own
 * marker must land BEFORE the middle donor's and the entity's own.
 */
@TableSuperclass
public class HookChainBaseDonor {

    @SuppressWarnings("unused")
    final List<String> firedHooks = new ArrayList<>();

    @BeforeInsert
    private void onBaseInsert() {
        firedHooks.add("base-insert");
    }

    @BeforeUpdate
    private void onBaseUpdate(HookChainBaseDonor old) {
        firedHooks.add("base-update");
    }

    @BeforeDelete
    private void onBaseDelete() {
        firedHooks.add("base-delete");
    }
}

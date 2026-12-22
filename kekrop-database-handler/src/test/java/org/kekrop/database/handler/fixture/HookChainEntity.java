package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeDelete;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.BeforeUpdate;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The BOTTOM ({@code @Table}) entity of the three-level hook-inheritance chain:
 * {@code HookChainEntity extends HookChainMiddleDonor extends HookChainBaseDonor}. Declares its own hook
 * of each kind — the entity's own generated hook member must call {@code super} FIRST (cascading into the
 * middle donor's, which itself cascades into the base donor's) and only THEN its own hook, so {@link
 * HookChainBaseDonor#firedHooks} ends up in base-first order: base, middle, entity.
 */
@Table
public class HookChainEntity extends HookChainMiddleDonor implements KekropEntity {

    @BeforeInsert
    private void onEntityInsert() {
        firedHooks.add("entity-insert");
    }

    @BeforeUpdate
    private void onEntityUpdate(HookChainEntity old) {
        firedHooks.add("entity-update");
    }

    @BeforeDelete
    private void onEntityDelete() {
        firedHooks.add("entity-delete");
    }
}

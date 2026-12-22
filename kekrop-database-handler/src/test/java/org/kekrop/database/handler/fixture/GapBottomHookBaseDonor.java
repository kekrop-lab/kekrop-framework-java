package org.kekrop.database.handler.fixture;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * "ordering under depth, gap at the BOTTOM": the TOP of a three-level
 * chain ({@link GapBottomHookBaseDonor} &lt;- {@link GapBottomHookMiddleDonor} &lt;-
 * {@link GapBottomHookEntity}) where the LEAF entity declares no hook of any kind at all. Both donor
 * levels' own {@code @BeforeInsert} must still fire through the entity's shell — an entity contributing
 * nothing of its own must not opt the whole chain out of firing.
 */
@TableSuperclass
public class GapBottomHookBaseDonor {

    @SuppressWarnings("unused")
    final List<String> firedHooks = new ArrayList<>();

    @BeforeInsert
    private void onBaseInsert() {
        firedHooks.add("base-insert");
    }
}

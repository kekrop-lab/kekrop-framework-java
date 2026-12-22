package org.kekrop.database.handler.fixture;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * "ordering under depth, gap in the MIDDLE": the TOP of a three-level
 * chain ({@link GapMiddleHookBaseDonor} &lt;- {@link GapMiddleHookMiddleDonor} &lt;-
 * {@link GapMiddleHookEntity}) where the MIDDLE level declares no hook of any kind at all. This donor's
 * own {@code @BeforeInsert} must still reach the entity's shell through the middle donor's relay-only
 * generated glue (a {@code kekropBeforeInsert} that only calls {@code super}, adding nothing of its
 * own) — a level with nothing to contribute must not break the chain or swallow what is below it.
 */
@TableSuperclass
public class GapMiddleHookBaseDonor {

    @SuppressWarnings("unused")
    final List<String> firedHooks = new ArrayList<>();

    @BeforeInsert
    private void onBaseInsert() {
        firedHooks.add("base-insert");
    }
}

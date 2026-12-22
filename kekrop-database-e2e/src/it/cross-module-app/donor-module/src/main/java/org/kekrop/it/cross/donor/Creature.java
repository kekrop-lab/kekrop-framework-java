package org.kekrop.it.cross.donor;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * cross-module e2e fixture — the MIDDLE donor of the three-level chain
 * ({@link Base} -&gt; {@code Creature} -&gt; {@code Player}/{@code Monster}): its own immediate
 * superclass is ANOTHER donor, so its own generated members must chain into {@link Base}'s via
 * {@code super} before whichever {@code @Table} subclass adds its own.
 *
 * <p>{@link #hookFireCount}, its own {@code private} {@code @Attribute}, is stamped by {@link #onSpawn}
 * (this donor's own {@code @BeforeInsert}) via {@link #bumpHookFireCount(int)} — deliberately
 * {@code protected}, non-{@code private}, so a {@code @Table} subclass CAN genuinely override
 * {@link #onSpawn} (JVMS 5.4.5) to prove the "an overridden hook fires exactly once" scope item
 * end-to-end, observed purely through the stored row: an entity that does NOT override sees exactly one
 * {@code +1}; an entity that DOES override and calls {@link #bumpHookFireCount(int)} itself controls the
 * increment entirely, and a broken double-fire suppression would apply that increment TWICE.
 */
@TableSuperclass
public abstract class Creature extends Base {

    @Attribute(type = ColumnType.INT, notNull = true)
    private Integer hookFireCount = 0;

    @BeforeInsert
    protected void onSpawn() {
        appendHookOrder("creature");
        bumpHookFireCount(1);
    }

    protected void bumpHookFireCount(int amount) {
        hookFireCount += amount;
    }

    public @Nullable Integer getHookFireCount() {
        return hookFireCount;
    }
}

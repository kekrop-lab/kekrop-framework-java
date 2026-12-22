package org.kekrop.it.cross.entity;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.it.cross.donor.Creature;

/**
 * cross-module e2e fixture — {@code Monster extends Creature} (donor-module), the SECOND
 * {@code @Table} entity sharing {@link org.kekrop.it.cross.donor.Base}'s donor-declared UNIQUE {@code tag}
 * index: each of {@code Player}'s and this class's own tables carries an
 * INDEPENDENT copy of that index, so the same {@code tag} value on both is legal — only a SECOND row on
 * the SAME table with the same {@code tag} is rejected.
 *
 * <p>Also this sandbox's "overridden hook fires exactly once" oracle (scope item 5): {@link #onSpawn}
 * genuinely OVERRIDES {@link Creature#onSpawn} (same name, zero-argument descriptor, non-{@code
 * private}) — a real JVMS 5.4.5 override across BOTH a package boundary and a MODULE boundary. If the
 * generated glue's double-fire suppression were broken, {@code hookFireCount} would read {@code 20}
 * instead of {@code 10} and {@code hookOrder} would repeat {@code "monster-override"} — both directly
 * visible in the stored row, never merely in the in-memory instance.
 */
@Table
public class Monster extends Creature implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 50, notNull = true)
    private String name;

    public Monster() {
    }

    public Monster(@NotNull String name) {
        this.name = name;
    }

    @Override
    @BeforeInsert
    protected void onSpawn() {
        appendHookOrder("monster-override");
        bumpHookFireCount(10);
    }

    public @Nullable String getName() {
        return name;
    }
}

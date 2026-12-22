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
 * cross-module e2e fixture — {@code Player extends Creature} (donor-module), a {@code @Table}
 * entity in a DIFFERENT module AND a DIFFERENT package from both of its donors ({@code Creature} and
 * {@link org.kekrop.it.cross.donor.Base}). Declares its OWN, SEPARATELY NAMED {@code @BeforeInsert} hook
 * ({@link #stampGreeting}) rather than overriding {@link Creature#onSpawn} — proving "the donor's
 * hook AND the entity's own hook both fire, base-first" (scope item 3), reading {@link
 * Creature#getHookFireCount} to prove the donor's own hook has ALREADY run by the time this entity's own
 * hook runs.
 */
@Table
public class Player extends Creature implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 50, notNull = true)
    private String name;

    @Attribute(type = ColumnType.STRING, length = 50)
    private @Nullable String greeting;

    public Player() {
    }

    public Player(@NotNull String name) {
        this.name = name;
    }

    /**
     * Own, separately named hook (does NOT override {@link Creature#onSpawn()}): reads {@link
     * Creature#getHookFireCount()}, which is only non-zero if {@link
     * org.kekrop.it.cross.donor.Base}'s and {@link Creature}'s own hooks already ran — the base-first
     * ordering oracle for the three-level chain.
     */
    @BeforeInsert
    private void stampGreeting() {
        appendHookOrder("player");
        greeting = "hookCount-" + getHookFireCount();
    }

    public @Nullable String getName() {
        return name;
    }

    public @Nullable String getGreeting() {
        return greeting;
    }
}

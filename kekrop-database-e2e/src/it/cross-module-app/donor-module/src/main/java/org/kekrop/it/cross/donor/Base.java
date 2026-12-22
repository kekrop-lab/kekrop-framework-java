package org.kekrop.it.cross.donor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/**
 * cross-module e2e fixture — the TOP donor of the three-level chain
 * ({@code Base -> Creature -> Player}/{@code Monster}), compiled in {@code donor-module}, woven at THIS
 * module's own build and reached by {@code entity-module} purely as a jar dependency (the load-bearing
 * case this whole Task exists to prove).
 *
 * <p>{@link #tag} is this donor's own {@code private} {@code @Attribute}: nullable, so unrelated tests
 * never need to set it, but declared with a donor-owned UNIQUE {@link Index} —
 * materialized independently on every {@code @Table} subclass's own table, never a shared constraint.
 *
 * <p>{@link #hookOrder} is the base-first-ordering oracle every entity in this sandbox reads back through
 * the stored row: each level's own {@code @BeforeInsert} hook appends its own marker via
 * {@link #appendHookOrder(String)} (a {@code protected} helper, reachable from a subclass in ANOTHER
 * PACKAGE and ANOTHER MODULE only through a {@code this}/subtype reference — ordinary JLS protected
 * access). A correct base-first weave produces {@code "base,creature,..."}; a double-fired hook would
 * repeat its own marker, directly visible in the persisted column.
 */
@TableSuperclass(indexes = {
        @Index(columns = "tag", unique = true)
})
public abstract class Base {

    @Attribute(type = ColumnType.STRING, length = 64)
    private @Nullable String tag;

    @Attribute(type = ColumnType.STRING, length = 200)
    private @Nullable String hookOrder;

    @BeforeInsert
    protected void stampBaseOrder() {
        appendHookOrder("base");
    }

    /**
     * Appends {@code marker} to {@link #hookOrder}, comma-separated — the single write path every level's
     * own hook in this chain uses, so the final column value is a complete, ordered trace of every hook
     * that actually fired for this row.
     */
    protected void appendHookOrder(@NotNull String marker) {
        hookOrder = (hookOrder == null) ? marker : hookOrder + "," + marker;
    }

    public @Nullable String getTag() {
        return tag;
    }

    public void setTag(@Nullable String tag) {
        this.tag = tag;
    }

    public @Nullable String getHookOrder() {
        return hookOrder;
    }
}

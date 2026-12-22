package org.kekrop.it.sample;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * e2e entity: a real {@code @Table} entity carrying one {@code
 * ColumnType.ENUM} attribute, woven by the real {@code kekrop-database-handler} codegen and run against
 * a real PostgreSQL — the shape own unit/engine-integration oracles cannot cover on
 * their own (no real schema reconciliation run twice against an existing column, no real startup scan
 * aborting a real {@code open(...)}, no real database to introspect).
 *
 * <p>Deliberately declares NO {@code id}/{@code save}/{@code delete} override — left entirely to
 * the build-time codegen, same discipline as {@link Product}. {@code tier} is deliberately left
 * nullable (no {@code notNull = true}) so the NULL-materializes-to-{@code null} half of
 * is exercisable on this same entity, with no second fixture needed.
 */
@Table
public class MembershipEntity implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 50, notNull = true)
    private String holder;

    @Attribute(type = ColumnType.ENUM, length = 10)
    private MembershipTier tier;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public MembershipEntity() {
    }

    public MembershipEntity(@NotNull String holder, @Nullable MembershipTier tier) {
        this.holder = holder;
        this.tier = tier;
    }

    public @Nullable String getHolder() {
        return holder;
    }

    public void setHolder(@Nullable String holder) {
        this.holder = holder;
    }

    public @Nullable MembershipTier getTier() {
        return tier;
    }

    public void setTier(@Nullable MembershipTier tier) {
        this.tier = tier;
    }
}

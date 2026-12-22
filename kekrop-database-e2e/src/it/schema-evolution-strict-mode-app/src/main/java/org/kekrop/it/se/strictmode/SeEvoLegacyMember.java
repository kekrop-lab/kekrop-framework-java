package org.kekrop.it.se.strictmode;

import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Schema-evolution "framework-owned columns are exempt" oracle:
 * {@code @Table(externalId = true, createdAt = true, updatedAt = true)} on a table that already holds
 * rows from before any of the three flags existed. All three are framework-owned, deterministically
 * seeded columns ({@code external_id}, {@code created_at}/{@code updated_at}) and are
 * exempt from the change-log requirement entirely ('s "Framework-owned exemption") —
 * {@code STRICT} mode opens this table with no covering entry at all. See {@code SeEvoLegacyMemberIT}.
 */
@Table(externalId = true, createdAt = true, updatedAt = true)
public class SeEvoLegacyMember implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 200, notNull = true)
    private String email;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public SeEvoLegacyMember() {
    }

    public @Nullable String getEmail() {
        return email;
    }

    public void setEmail(@Nullable String email) {
        this.email = email;
    }
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/**
 * A donor whose own unique index carries nullsNotDistinct, beside a plain unique index over the same
 * column: both must reach each subclass table, the flag intact.
 */
@TableSuperclass(
        indexes = {
            @Index(columns = "email", unique = true, nullsNotDistinct = true),
            @Index(columns = "email", unique = true)
        })
public class NullsNotDistinctDonorValidDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String email;
}

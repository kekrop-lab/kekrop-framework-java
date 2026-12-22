package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.TableSuperclass;

/**
 * A donor whose own indexes break the nullsNotDistinct rules (the flag without unique; the flag on a unique
 * GIN index, which is two violations): the build must fail at THIS donor's dispatch with one complete report
 * of three violations.
 */
@TableSuperclass(
        indexes = {
            @Index(columns = "email", nullsNotDistinct = true),
            @Index(
                    columns = "doc",
                    method = IndexMethod.GIN,
                    unique = true,
                    nullsNotDistinct = true)
        })
public class NullsNotDistinctDonorBadDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String email;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

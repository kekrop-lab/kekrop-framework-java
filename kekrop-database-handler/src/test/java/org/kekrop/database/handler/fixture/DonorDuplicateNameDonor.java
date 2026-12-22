package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * validation 3: a {@link TableSuperclass @TableSuperclass} donor declaring an
 * {@code @Attribute} field ({@code legacyName}, explicitly renamed to the logical name {@code
 * shared_name}) that {@link DonorDuplicateNameEntity} — the {@code @Table} subclass extending it — ALSO
 * resolves to, under a different Java field name ({@code sharedName}, via the plain snake_case default).
 * Fully valid standing alone; the collision is visible only across the chain.
 */
@TableSuperclass
public class DonorDuplicateNameDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "shared_name")
    private String legacyName;
}

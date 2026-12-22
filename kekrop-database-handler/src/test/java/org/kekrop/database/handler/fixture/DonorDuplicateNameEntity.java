package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * validation 3: a {@link Table @Table} entity whose own {@code @Attribute} field
 * ({@code sharedName}, snake_case default {@code shared_name}) resolves to the SAME logical name as its
 * donor superclass's own ({@link DonorDuplicateNameDonor}'s {@code legacyName}, explicitly named {@code
 * shared_name}) — {@code TableHandler.collectDonorChainAttributeInfos}'s visible-chain check must fire.
 */
@Table
public class DonorDuplicateNameEntity extends DonorDuplicateNameDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String sharedName;
}

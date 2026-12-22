package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * The topmost donor of the valid-GIN-donor chain: contributes the JSONB column {@code doc} and declares no
 * index of its own.
 */
@TableSuperclass
public class GinIndexDonorJsonbBaseDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * The topmost donor of the valid-TRGM-donor chain: contributes the STRING column {@code label} and declares
 * no index of its own.
 */
@TableSuperclass
public class TrgmIndexDonorBaseDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}

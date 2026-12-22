package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * — shared-donor probe: the second entity sharing {@link
 * IndexDonorDeclaredTwoLevelDonor} with {@link IndexDonorDeclaredSiblingEntityA} — see that fixture's
 * Javadoc.
 */
@Table
public class IndexDonorDeclaredSiblingEntityB extends IndexDonorDeclaredTwoLevelDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String labelB;
}

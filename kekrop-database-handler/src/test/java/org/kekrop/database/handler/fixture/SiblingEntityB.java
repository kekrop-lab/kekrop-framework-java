package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture (shared-donor adversarial probe): the second entity sharing {@link
 * AttributeDonorBase} with {@link SiblingEntityA} — see that fixture's Javadoc.
 */
@Table
public class SiblingEntityB extends AttributeDonorBase implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String labelB;
}

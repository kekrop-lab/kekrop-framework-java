package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Fixture (deep-chain adversarial probe): the SECOND donor of the four-level
 * chain, itself extending {@link DeepChainLevel1Donor}.
 */
@TableSuperclass
public class DeepChainLevel2Donor extends DeepChainLevel1Donor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String fieldB;
}

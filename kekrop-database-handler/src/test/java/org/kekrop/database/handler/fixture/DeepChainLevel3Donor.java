package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Fixture (deep-chain adversarial probe): the THIRD donor of the four-level
 * chain, itself extending {@link DeepChainLevel2Donor} — "a donor extending another donor extending a
 * third" in full: {@code DeepChainLevel3Donor -> DeepChainLevel2Donor -> DeepChainLevel1Donor}.
 */
@TableSuperclass
public class DeepChainLevel3Donor extends DeepChainLevel2Donor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String fieldC;
}

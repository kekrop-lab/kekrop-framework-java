package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture (deep-chain adversarial probe): the {@code @Table} entity at the
 * BOTTOM of the four-level chain — {@code DeepChainEntity -> DeepChainLevel3Donor -> DeepChainLevel2Donor
 * -> DeepChainLevel1Donor}. The woven result must carry all four classes' own {@code @Attribute} fields
 * (plus the implicit version) and hydrate/read every one through the three-hop {@code super} chain.
 */
@Table
public class DeepChainEntity extends DeepChainLevel3Donor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String fieldD;
}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Fixture (deep-chain adversarial probe): the TOP of a FOUR-level chain
 * ({@code DeepChainLevel1Donor <- DeepChainLevel2Donor <- DeepChainLevel3Donor <- DeepChainEntity}),
 * exercising "a donor extending another donor extending a third" — the shape where an over-eager unannotated-gap walk would show up.
 */
@TableSuperclass
public class DeepChainLevel1Donor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String fieldA;
}

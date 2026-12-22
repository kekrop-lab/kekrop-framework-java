package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * validation 2: a {@link Table @Table} entity reaching the {@link
 * AttributeDonorBase} donor only through the unannotated {@link DonorGapUnannotatedMiddle} — {@code
 * TableHandler.walkForUnannotatedGapViolation} must fire, addressed by this entity's class name.
 */
@Table
public class DonorGapEntity extends DonorGapUnannotatedMiddle implements KekropEntity {}

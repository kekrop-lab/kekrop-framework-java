package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Declares no hook of its own, but extends {@link PublicHookDonor}, whose {@code @BeforeInsert} reaches this
 * entity through the donor chain: the generated access must still answer {@code true} for {@code
 * declaresBeforeInsert()} and {@code false} for the two kinds nothing in the chain declares.
 */
@Table
public class DonorOnlyHookEntity extends PublicHookDonor implements KekropEntity {}

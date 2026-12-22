package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Fixture (unresolvable-ancestor tolerance probe): a {@code @Table} entity
 * whose superclass, {@link GhostDonorForGapTolerance}, the driving test deliberately never copies into
 * this run's {@code classesDir} — simulating an ancestor that lives outside this build (a different
 * module's jar, precedent: {@code TransitiveBaseEntity}). The NEW unannotated-gap walk ({@code
 * TableHandler#walkForUnannotatedGapViolation}) must apply the SAME tri-state tolerance the pre-existing
 * walk already established for this class of lookup — "could not be proven" is silently
 * skipped, never reported as a violation — so this entity builds successfully with only its own declared
 * attribute, even though its superclass happens to BE a donor this build simply cannot see.
 * <p>
 * Declares {@link KekropEntity} directly (rather than relying on the unresolvable ancestor to supply it)
 * so the UNRELATED check is not itself what is under test here.
 */
@Table
public class UnresolvableAncestorGapEntity extends GhostDonorForGapTolerance
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String ownField;
}

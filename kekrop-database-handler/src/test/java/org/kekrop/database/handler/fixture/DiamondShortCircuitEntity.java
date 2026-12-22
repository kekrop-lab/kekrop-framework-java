package org.kekrop.database.handler.fixture;

import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity with TWO direct superinterfaces: {@link UnresolvedAncestorMarker} (left
 * uncompiled by the short-circuit oracle — out-of-build, unresolvable) declared FIRST, and
 * {@link ProvingContract} (in-build, extends {@link org.kekrop.database.KekropEntity}) declared second.
 * <p>
 * The walk resolves {@code IMPLEMENTS} via {@link ProvingContract} regardless of arm order
 * (mirrors {@code TableHandlerTest}'s {@code implementsArmShortCircuitsAheadOfAnUnresolvedSiblingArm});
 * this engine-integration fixture adds what that hand-built-model unit test cannot observe — that the
 * FIRST arm's swallowed resolution failure, captured into {@code TableHandler}'s one-slot {@code
 * firstUnresolvedAncestor} box BEFORE the SECOND arm proves {@code IMPLEMENTS}, never actually reaches a
 * WARN: {@code EntityReach.IMPLEMENTS} short-circuits past the {@code UNRESOLVED} check entirely.
 */
@Table
public class DiamondShortCircuitEntity implements UnresolvedAncestorMarker, ProvingContract {}

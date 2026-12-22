package org.kekrop.database.handler.fixture;

import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity with TWO simultaneously out-of-build ancestors — a superinterface
 * ({@link UnresolvedAncestorMarker}) AND a superclass ({@link TransitiveBaseEntity}) — neither of which
 * the determinism oracle copies into its staged classes folder. Proves the
 * walk's "first unresolved ancestor" capture is DETERMINISTIC: {@code
 * TableHandler.reachOfKekropEntity} walks interfaces before the superclass at every node (its own
 * Javadoc: "interfaces before superclass, each walked depth-first"), so the captured ancestor is ALWAYS
 * the interface, never the superclass, however many times the walk runs.
 */
@Table
public class EntityWithBothUnresolvedSuperclassAndInterface extends TransitiveBaseEntity
        implements UnresolvedAncestorMarker {}

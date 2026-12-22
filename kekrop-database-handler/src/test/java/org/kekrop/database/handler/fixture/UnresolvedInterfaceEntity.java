package org.kekrop.database.handler.fixture;

import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity implementing {@link UnresolvedAncestorMarker}, an interface the
 * engine-integration harness deliberately leaves uncompiled in the staged run's classes folder —
 * simulating an out-of-build superinterface ancestor (mirrors {@link UnresolvedSuperclassEntity}'s
 * superclass-side scenario). The {@code KekropEntity} hierarchy walk cannot resolve {@link
 * UnresolvedAncestorMarker} from disk in that setup, so it ends {@code UNRESOLVED}.
 */
@Table
public class UnresolvedInterfaceEntity implements UnresolvedAncestorMarker {}

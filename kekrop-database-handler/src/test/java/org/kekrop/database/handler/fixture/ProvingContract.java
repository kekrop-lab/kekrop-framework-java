package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;

/**
 * An in-build superinterface that itself extends {@link KekropEntity} — the "proving" leg of {@link
 * DiamondShortCircuitEntity}'s two-armed hierarchy, used by the short-circuit
 * engine-integration oracle ("no warn leaks from an abandoned unresolved sibling arm").
 */
public interface ProvingContract extends KekropEntity {}

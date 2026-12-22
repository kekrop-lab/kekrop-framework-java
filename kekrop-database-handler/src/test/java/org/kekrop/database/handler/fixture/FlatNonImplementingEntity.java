package org.kekrop.database.handler.fixture;

import org.kekrop.database.Table;

/**
 * A fully flat {@link Table @Table} entity — no superclass, no interfaces at all — that genuinely omits
 * {@code implements KekropEntity}. The hierarchy walk has nothing left unresolved by
 * construction ({@code reachOfKekropEntity}'s Javadoc, {@code TableHandler}) and resolves
 * {@code DOES_NOT_IMPLEMENT}, a hard build-time violation. Used by the engine-integration
 * test to pin that this hard-violation path emits NO warn line — the build already fails with the
 * existing {@code KekropDatabaseException} instead.
 */
@Table
public class FlatNonImplementingEntity {}

package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;

/**
 * An in-build, non-{@code @Table} base class implementing {@link KekropEntity} directly — used by
 * {@link TransitiveEntity} to prove the transitive superclass walk against REAL compiled
 * bytecode read through the Class-File API ({@code Context.neighbor}), complementing the hand-built-model coverage in
 * {@code TableHandlerTest}. Never itself {@code @Table}-annotated, so it is only ever reached as a
 * neighbor, never dispatched to {@code TableHandler} directly.
 */
public class TransitiveBaseEntity implements KekropEntity {}

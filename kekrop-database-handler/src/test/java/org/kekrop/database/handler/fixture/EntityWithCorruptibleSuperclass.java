package org.kekrop.database.handler.fixture;

import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity whose superclass, {@link CorruptibleBaseEntity}, is the
 * engine-integration harness's dedicated "ancestor {@code .class} present but corrupt" fixture: the test
 * stages a REAL, deliberately corrupted {@code CorruptibleBaseEntity.class} at its expected path (as
 * opposed to leaving it absent, {@link UnresolvedSuperclassEntity}'s scenario), so the
 * {@code KekropEntity} hierarchy walk's {@code Context.neighbor(String)} call for it throws on the
 * corrupted bytes rather than on a missing file.
 * <p>
 * Also used, unmodified, for that same test's "ancestor absent" baseline sub-scenario — the SAME
 * entity+ancestor pair as the corrupt sub-scenario, so the two resulting WARN lines can only differ
 * because of the corruption itself, never because of an unrelated entity/ancestor name change.
 */
@Table
public class EntityWithCorruptibleSuperclass extends CorruptibleBaseEntity {}

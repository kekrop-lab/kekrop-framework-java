package org.kekrop.database.handler.fixture;

import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity whose superclass, {@link TransitiveBaseEntity}, is the
 * engine-integration harness's controlled unresolvable ancestor: the test deliberately does NOT copy a
 * valid {@code TransitiveBaseEntity.class} into the staged run's classes folder, simulating an ancestor
 * that lives outside this build (a different module's jar, a JDK class). The {@code
 * KekropEntity} hierarchy walk cannot resolve {@link TransitiveBaseEntity} from disk in that setup, so it
 * ends {@code UNRESOLVED}: no violation is reported, and wants a build-time WARN naming this
 * entity and its unresolvable ancestor instead.
 * <p>
 * Serves the "ancestor {@code .class} absent" scenario only (tests 1 and 6 of {@code
 * TableHandlerUnresolvedHierarchyWarnEngineIntegrationTest}) and the transitive-walk
 * coverage. The "ancestor {@code .class} present but corrupt" scenario is served
 * by a separate, dedicated pair — {@link EntityWithCorruptibleSuperclass} /
 * {@link CorruptibleBaseEntity} — kept apart precisely so this fixture's shape stays undisturbed by that
 * corruption technique's requirement for a real declared method.
 */
@Table
public class UnresolvedSuperclassEntity extends TransitiveBaseEntity {}

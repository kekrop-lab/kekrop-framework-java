package org.kekrop.database.core.changelog;

/**
 * The change-log discovery seam {@code KekropDatabase.open(...)} discovers via {@link
 * java.util.ServiceLoader} — the change-log sibling of {@link
 * org.kekrop.database.core.metadata.KekropEntityRegistrar}, mirroring its shape: a class discovered
 * via a {@code META-INF/services} registration, instantiated through a public no-arg constructor and
 * invoked through a stable, reflection-free call target.
 *
 * <p><b>No once-per-JVM sticky-failure latch, unlike {@link
 * org.kekrop.database.core.metadata.KekropEntityRegistrar}.</b> {@link
 * ChangeLogRegistry#register} is idempotent per {@link ChangeLog#databaseName()} — a repeat
 * registration of an already-registered database name is a silent no-op, not a duplicate-registration
 * error — so {@link ChangeLogRunner} can re-run discovery on every {@code open(...)} call (including a
 * same-JVM close/reopen cycle under the same registry name) with no latch state to maintain. The entity
 * registrar's sticky-failure and duplicate-provider diagnostics exist because an entity's {@code
 * TableMeta} is a permanent, per-class registration that never changes shape mid-JVM; a database's change
 * log is read fresh on every call. The cost is one extra {@link java.util.ServiceLoader#load(Class)
 * ServiceLoader#load} and a no-op re-registration per {@code open(...)}, cheap next to the DDL work
 * reconciliation does on the same call.
 *
 * <p><b>Every discovered implementation is invoked, not only the first one found</b>, so no provider is
 * silently starved (the defect {@link org.kekrop.database.core.metadata.KekropEntityRegistrar} also
 * avoids).
 */
public interface ChangeLogRegistrar {

    /**
     * Builds and registers this provider's {@link ChangeLog} into {@link ChangeLogRegistry} — called
     * once per discovered provider, per {@code open(...)} call that reaches {@link ChangeLogRunner}'s
     * discovery step.
     */
    void registerAll();
}

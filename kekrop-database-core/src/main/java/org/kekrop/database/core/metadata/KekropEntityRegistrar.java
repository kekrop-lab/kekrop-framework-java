package org.kekrop.database.core.metadata;

/**
 * The generated-code discovery seam {@code KekropDatabase.open(...)} discovers via {@link
 * java.util.ServiceLoader}: one implementation PER {@code @Table} ENTITY —
 * {@code kekrop-database-handler} generates one {@code <Entity>KekropRegistrar}, in the entity's own
 * package, for every processed entity — each registering that ONE entity's own metadata into
 * {@link EntityRegistry} (and its sibling access/field-name doors) when {@link #registerAll} is
 * called.
 *
 * <p><b>Not meant to be implemented by hand.</b> This interface exists so a build-time-generated class
 * can be instantiated through {@link java.util.ServiceLoader}'s own contract (discovery via a {@code
 * META-INF/services} registration, instantiation via a public no-arg constructor) and invoked through a
 * stable, reflection-free call target on {@code this}. It is the generated-code seam, not an extension
 * point for application code: {@code kekrop-database-core} never classloads or invokes an implementation
 * of this interface that {@code kekrop-database-handler} did not itself generate.
 *
 * <p><b>Every discovered implementation is invoked, not only the first one found.</b> A fixed generated
 * qualified name would load only whichever entity-declaring module's class the classloader found first,
 * silently starving every other module on the classpath; discovery is therefore per entity, not per
 * module. See {@code KekropDatabase}'s registrar-discovery latch for the once-per-JVM and
 * all-or-nothing contract.
 */
public interface KekropEntityRegistrar {

    /**
     * Registers this ONE {@code @Table} entity's metadata into {@link EntityRegistry} (table
     * metadata, {@link EntityAccess}, and the field-to-column map) — called once per discovered
     * provider, per JVM, by {@code KekropDatabase.open(...)}'s registrar-discovery latch. Each generated
     * {@code <Entity>KekropRegistrar} implementation registers exactly the one entity it was generated
     * for — never a whole module's worth of entities.
     */
    void registerAll();
}

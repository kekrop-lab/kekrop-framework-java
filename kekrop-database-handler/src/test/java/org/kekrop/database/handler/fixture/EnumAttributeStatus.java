package org.kekrop.database.handler.fixture;

/**
 * A plain, ordinary enum used as the domain type of {@link EnumAttributeEntity}'s {@code status}
 * attribute — a real, separately compiled class the engine reaches through
 * {@code Context.neighbor(String)}'s compile-classpath fallback, never copied into the
 * engine run's {@code classesDir} alongside the entity itself. That is deliberate: it is exactly the
 * "an enum living in a dependency jar is reachable" scenario's feasibility note names,
 * exercised here without a real second module or jar.
 */
public enum EnumAttributeStatus {
    ACTIVE,
    INACTIVE,
    PENDING
}

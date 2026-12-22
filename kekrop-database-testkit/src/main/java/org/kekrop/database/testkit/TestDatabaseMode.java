package org.kekrop.database.testkit;

/**
 * Which of the testkit's modes a fixture is allowed to use — the <b>explicit manual
 * override</b> alongside the automatic rule.
 *
 * <p>Why an override exists: {@code DATABASE-TESTKIT-MODES-1}.
 *
 * <p>Narrowing: {@code DATABASE-TESTKIT-MODES-5}.
 */
public enum TestDatabaseMode {

    /**
     * The selection rule of {@link TestDatabaseProviderSelector}, unmodified: an explicitly named
     * database first, a Testcontainers-started one second, a fail-fast naming both remedies when neither
     * can serve. The default, and what a fixture that never calls {@code mode(...)} gets.
     */
    AUTOMATIC,

    /**
     * Only the externally-named database ({@link EnvironmentDatabaseProvider}). Testcontainers is not
     * tried even when it is on the classpath — the case this exists for: a container arriving
     * transitively into a run that is meant to reach a shared database.
     */
    ENVIRONMENT,

    /**
     * Only the Testcontainers-started database ({@link TestcontainersDatabaseProvider}). Connection
     * settings are not consulted even when they are present — for a run that must exercise a
     * disposable, known-empty database regardless of what the environment happens to name.
     */
    TESTCONTAINERS
}

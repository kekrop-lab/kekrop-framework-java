/**
 * The database feature's published test-support artifact: everything a project needs to run
 * its own tests against a real database without hand-copying a fixture out of this repository.
 *
 * <p>Three things live here, and deliberately nothing else:
 * {@link org.kekrop.database.testkit.ConnectionSettings} plus the provider seam that resolves it
 * ({@link org.kekrop.database.testkit.TestDatabaseProvider},
 * {@link org.kekrop.database.testkit.EnvironmentDatabaseProvider},
 * {@link org.kekrop.database.testkit.TestcontainersDatabaseProvider},
 * {@link org.kekrop.database.testkit.TestDatabaseProviderSelector}, with
 * {@link org.kekrop.database.testkit.TestDatabaseMode} as the manual override over its automatic rule);
 * the schema reset
 * ({@link org.kekrop.database.testkit.SchemaReset}); and the JUnit 5 fixture that ties them together
 * ({@link org.kekrop.database.testkit.KekropDatabaseExtension}).
 *
 * <p>Nothing here is on an application's runtime path — this artifact belongs in a consumer's {@code
 * test} scope: {@code DATABASE-TESTKIT-STRUCTURE-5}. It is nonetheless an ordinary published {@code jar}
 * rather than test-only output, because a test-jar does not carry its own dependency closure to
 * consumers.
 *
 * <p>The module's contract and its recorded decisions: {@code DATABASE-TESTKIT-STRUCTURE-1}.
 */
package org.kekrop.database.testkit;

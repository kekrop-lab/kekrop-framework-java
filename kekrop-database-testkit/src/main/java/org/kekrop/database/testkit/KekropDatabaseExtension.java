package org.kekrop.database.testkit;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

/**
 * The testkit's JUnit 5 fixture: a database with every table empty and an open
 * {@link KekropDatabase}, handed to a test as a parameter, for a consumer that would otherwise hand-copy
 * this scaffolding.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * class OrderRepositoryIT {
 *
 *     @RegisterExtension
 *     static final KekropDatabaseExtension DATABASE = KekropDatabaseExtension.builder()
 *             .jdbcUrlVariable("MYAPP_IT_JDBC_URL")
 *             .jdbcUrlDefault("jdbc:postgresql://localhost:5432/myapp_it")
 *             .userVariable("MYAPP_IT_DB_USER").userDefault("myapp_it")
 *             .passwordVariable("MYAPP_IT_DB_PASSWORD").passwordDefault("myapp_it")
 *             .databaseName("orders")
 *             .tableNamePrefix("orders_")
 *             .build();
 *
 *     @Test
 *     void persistsAnOrder(KekropDatabase database) {
 *         // every table is empty, the database is open, and it is closed again afterwards
 *     }
 * }
 * }</pre>
 *
 * <h2>Why a builder and {@code @RegisterExtension}, rather than annotation attributes</h2>
 *
 * <p>The configuration mechanism is a builder rather than annotation attributes, and the reasoning is
 * a property of <i>what has to be configured</i> rather than a matter of taste. An annotation attribute
 * can only carry a compile-time constant. The values this fixture needs already include one thing that
 * is not a constant — {@link EnvironmentDatabaseProvider.EnvironmentLookup}, the seam that makes
 * settings resolution testable and admits a programmatic override — and the Testcontainers mode added
 * two more of its own ({@link Builder#containerImage(String)} and {@link
 * Builder#mode(TestDatabaseMode)}). An annotation would therefore cover part of the configuration and
 * need a second, divergent mechanism beside it for the rest; a builder covers all of it with one.
 * {@code @ExtendWith(KekropDatabaseExtension.class)} is deliberately not supported either:
 * {@code DATABASE-TESTKIT-BUILDER-8}.
 *
 * <p>The field must be {@code static}: {@code DATABASE-TESTKIT-FIXTURE-5}.
 *
 * <h2>Which database it connects to</h2>
 * <ol>
 *   <li>the database the connection settings <b>name</b> ({@link EnvironmentDatabaseProvider}) — naming
 *       one is a deliberate act, the CI path and the shared-stand path, so it wins;</li>
 *   <li>otherwise, a PostgreSQL container the testkit <b>starts itself</b>, when Testcontainers is on the
 *       test classpath ({@link TestcontainersDatabaseProvider}); Testcontainers is optional and not
 *       inherited, so its absence simply means this mode does not apply;</li>
 *   <li>otherwise, a <b>failure</b> naming both remedies — never a skip, never an in-memory substitute.</li>
 * </ol>
 *
 * <p>{@link Builder#mode(TestDatabaseMode)} pins that choice when the automatic rule cannot decide the
 * case at hand — Testcontainers arriving transitively into a run meant for a shared database is the one
 * it exists for. A pinned mode narrows the candidate list and is named in the failure message, so a run
 * that fails under a pin never leaves a reader wondering why the other mode was not tried.
 *
 * <h2>Lifecycle</h2>
 * <ul>
 *   <li><b>Per class</b> — the provider is selected and acquired once ({@link
 *       TestDatabaseProviderSelector}), and released when the class is done, so
 *       selection and acquisition happen once per test class, not once per test. The container mode
 *       serves the class from the container shared by the whole test JVM (DATABASE-TESTKIT-CONTAINERS-22),
 *       which the release does not stop.</li>
 *   <li><b>Per test</b> — the database is emptied and a fresh {@link KekropDatabase} is opened before
 *       the test body sees it, then closed afterwards (the schema itself stays). The schema is built
 *       once per test JVM for a (JDBC URL, database name, table-name prefix) key: while the schema fingerprint still equals
 *       the one recorded after that build, only the data is reset (DATABASE-TESTKIT-DATARESET-1);
 *       otherwise, and for the first test of a key, the whole {@code public} schema is dropped
 *       ({@link SchemaReset}) and rebuilt by the open, and the fingerprint is recorded again
 *       (DATABASE-TESTKIT-FIXTURE-15). A test that changes the schema therefore costs the next test a
 *       rebuild, but only for what the fingerprint covers (DATABASE-TESTKIT-FINGERPRINT-1,
 *       DATABASE-TESTKIT-FINGERPRINT-2). Opening per test makes schema reconciliation run on every
 *       test, which is the behaviour a test of generated persistence code is actually relying on.</li>
 * </ul>
 *
 * <p><b>Where a {@link KekropDatabase} parameter is resolvable — and where it deliberately is not.</b>
 * Only on a {@code @Test}, {@code @BeforeEach} or {@code @AfterEach} parameter. A <b>test-class
 * constructor</b> parameter and a {@code @BeforeAll} parameter are deliberately <b>not</b> supported,
 * and cannot be: the database is opened per test, which is strictly after the test instance has been
 * constructed (and, under {@code @TestInstance(PER_CLASS)}, after {@code beforeAll} too).
 * The constructor half is a recorded deviation from "test-method/constructor parameter" —
 * {@code resolveParameter} names it explicitly instead of failing with a bare "not
 * resolvable", and {@code DATABASE-TESTKIT-FIXTURE-4} records it too.
 *
 * <h2>One fixture per test class</h2>
 *
 * <p>Register exactly one {@code KekropDatabaseExtension} on a test class. Two on the same class do not
 * work, and the two obstacles are structural rather than defects waiting to be fixed:
 * <ul>
 *   <li><b>Competing parameter resolvers.</b> Both fixtures are {@link ParameterResolver}s answering on
 *       the parameter's <i>type</i>, so JUnit finds two claimants for one {@link KekropDatabase}
 *       parameter and refuses outright — {@code Discovered multiple competing ParameterResolvers} — from
 *       neither of them. The second claimant here is not some hypothetical third party: it is the other
 *       fixture on the same class.</li>
 *   <li><b>Each reset destroys the other's tables or data.</b> {@link #beforeEach} resets the database
 *       before opening (the data of every table, or the whole {@code public} schema), and JUnit runs
 *       callbacks in registration order — so the second fixture's reset wipes what the first fixture's
 *       open had just built or seeded, with the first still believing it exists. {@code tableNamePrefix} cannot separate them: the data reset
 *       truncates every table of the schema and the full path drops it with
 *       {@code DROP SCHEMA ... CASCADE}, neither limited to a prefix. Two logical
 *       databases in one test class would need two <b>physical</b> databases, which this fixture does
 *       not support.</li>
 * </ul>
 *
 * <p>Supporting the shape would mean giving up the per-test reset of the whole schema, which is the isolation
 * this fixture exists to provide — so it is withdrawn, not deferred. {@code databaseName} and
 * {@code tableNamePrefix} are parameters so that <b>different test classes and different consuming
 * modules</b> can differ from one another, never so that one class can hold two fixtures.
 *
 * <p>No parallelism: {@code DATABASE-TESTKIT-FIXTURE-11}.
 *
 * <p>An unreachable database fails the test: {@code DATABASE-TESTKIT-MODES-10}.
 */
public final class KekropDatabaseExtension
        implements BeforeAllCallback,
                AfterAllCallback,
                BeforeEachCallback,
                AfterEachCallback,
                ParameterResolver {

    private static final @NotNull String DATABASE_KEY = "database";

    /**
     * This instance's own store namespace, keyed on the instance ({@code DATABASE-TESTKIT-FIXTURE-8}). A
     * {@link KekropDatabase} lost to a shared store cell would keep its connection pool open and stay in
     * the core's static registry under its name, surfacing later as an "already open" failure that
     * points nowhere near the cause.
     *
     * <p>Two fixtures on one class are not supported: {@code DATABASE-TESTKIT-FIXTURE-9}.
     *
     * <p>{@link #resolveParameter} stays correct under this: it reads the store of the same instance
     * that wrote it.
     */
    private final @NotNull ExtensionContext.Namespace namespace =
            ExtensionContext.Namespace.create(KekropDatabaseExtension.class, this);

    /**
     * Where the JDBC URL comes from — {@code null} only for a fixture pinned to {@link
     * TestDatabaseMode#TESTCONTAINERS}, which never consults the environment, and where demanding a
     * variable name would only make the caller invent one. Every other mode requires it at {@link
     * Builder#build()}.
     */
    private final @Nullable EnvironmentDatabaseProvider.Binding jdbcUrl;

    private final @Nullable EnvironmentDatabaseProvider.Binding user;
    private final @Nullable EnvironmentDatabaseProvider.Binding password;
    private final @NotNull EnvironmentDatabaseProvider.EnvironmentLookup environment;
    private final @NotNull String databaseName;
    private final @NotNull String tableNamePrefix;
    private final @NotNull TestDatabaseMode mode;
    private final @NotNull String containerImage;
    private final @Nullable List<TestDatabaseProvider> candidatesOverride;

    private @Nullable TestDatabaseProvider provider;
    private @Nullable ConnectionSettings settings;

    /**
     * The one connection the reset (data or full) and the fingerprint read of every test in the class run
     * on ({@code DATABASE-TESTKIT-FIXTURE-2}): opened in {@link #beforeAll}, closed in {@link #afterAll}. Held in a
     * field beside {@link #provider}, whose span it shares, rather than in a store cell.
     */
    private @Nullable Connection resetConnection;

    /**
     * How many containers (the test class, plus any {@code @Nested} class inheriting this same static
     * field) are currently inside their {@code beforeAll}/{@code afterAll} span. The provider is
     * acquired when this rises from zero and released when it falls back to zero — without the count, a
     * nested class's own {@code afterAll} would release the provider while its enclosing class still has
     * tests to run. Plain {@code int} rather than an atomic: this fixture forbids parallel execution
     * (see the class Javadoc), so there is no concurrent writer to guard against.
     */
    private int activeContainers;

    private KekropDatabaseExtension(
            @Nullable EnvironmentDatabaseProvider.Binding jdbcUrl,
            @Nullable EnvironmentDatabaseProvider.Binding user,
            @Nullable EnvironmentDatabaseProvider.Binding password,
            @NotNull EnvironmentDatabaseProvider.EnvironmentLookup environment,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix,
            @NotNull TestDatabaseMode mode,
            @NotNull String containerImage,
            @Nullable List<TestDatabaseProvider> candidatesOverride) {
        this.jdbcUrl = jdbcUrl;
        this.user = user;
        this.password = password;
        this.environment = environment;
        this.databaseName = databaseName;
        this.tableNamePrefix = tableNamePrefix;
        this.mode = mode;
        this.containerImage = containerImage;
        this.candidatesOverride = candidatesOverride;
    }

    /**
     * @return a new builder; {@link Builder#jdbcUrlVariable(String)} is the one required setting — unless
     *         the fixture is pinned to {@link TestDatabaseMode#TESTCONTAINERS}, which never consults the
     *         environment and therefore needs no variable name
     */
    public static @NotNull Builder builder() {
        return new Builder();
    }

    /**
     * The connection settings this fixture resolved for the current test class, for a test that needs
     * them directly (a raw JDBC assertion beside the framework path, say).
     *
     * @return the acquired settings
     * @throws KekropTestkitException if no provider has been acquired yet — see {@link #beforeEach}
     */
    public @NotNull ConnectionSettings settings() {
        ConnectionSettings acquired = settings;
        if (acquired == null) {
            throw new KekropTestkitException(notAcquiredMessage());
        }
        return acquired;
    }

    /**
     * The database this fixture opened for the current test, for a caller that holds the extension
     * context but no {@code KekropDatabase} parameter (another extension, a callback). It is the very
     * instance a {@code KekropDatabase} parameter resolves to inside the test, {@code @BeforeEach} and
     * {@code @AfterEach}. Opens, resets and closes nothing.
     *
     * <p>Contract: {@code DATABASE-TESTKIT-FIXTURE-13}.
     *
     * @param context the extension context of a test, {@code @BeforeEach} or {@code @AfterEach}; never
     *                {@code null}
     * @return the open database, never {@code null}
     * @throws KekropTestkitException if no database is open for this context: a class-level context,
     *         a point before {@link #beforeEach} opened one, or after {@link #afterEach} closed it
     */
    public @NotNull KekropDatabase database(@NotNull ExtensionContext context) {
        KekropDatabase database =
                context.getStore(namespace).get(DATABASE_KEY, KekropDatabase.class);
        if (database == null) {
            throw new KekropTestkitException(
                    "KekropDatabaseExtension has opened no database for this context: a database exists "
                            + "only between beforeEach and afterEach of a test, so it is absent in a "
                            + "class-level context, before beforeEach has opened it, and after afterEach "
                            + "has closed it.");
        }
        return database;
    }

    @Override
    public void beforeAll(@NotNull ExtensionContext context) {
        acquireProvider();
        ConnectionSettings acquired = settings;
        // Opened last, so a failure here leaves no connection to leak; the provider is released by
        // the
        // afterAll JUnit still runs. A nested class inheriting this field reuses the enclosing one.
        if (resetConnection == null && acquired != null) {
            try {
                // The container mode retries a transport failure (DATABASE-TESTKIT-CONTAINERS-31);
                // the
                // environment mode connects exactly once, as before.
                resetConnection =
                        isContainerMode()
                                ? RetryingDataSource.over(acquired).getConnection()
                                : acquired.openConnection();
            } catch (SQLException e) {
                throw new KekropTestkitException(
                        "Could not open the reset connection to "
                                + acquired.jdbcUrl()
                                + ": "
                                + e.getMessage(),
                        e);
            }
        }
    }

    @Override
    public void afterAll(@NotNull ExtensionContext context) {
        RuntimeException failure = null;
        // Only the last container leaving closes the connection, as it alone releases the provider.
        if (activeContainers <= 1) {
            try {
                closeResetConnection();
            } catch (RuntimeException closeFailure) {
                failure = closeFailure;
            }
        }
        try {
            releaseProvider();
        } catch (RuntimeException releaseFailure) {
            if (failure == null) {
                throw releaseFailure;
            }
            failure.addSuppressed(releaseFailure);
        }
        if (failure != null) {
            throw failure;
        }
    }

    private boolean isContainerMode() {
        return provider instanceof TestcontainersDatabaseProvider;
    }

    private void closeResetConnection() {
        Connection connection = resetConnection;
        resetConnection = null;
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                throw new KekropTestkitException(
                        "Could not close the reset connection: " + e.getMessage(), e);
            }
        }
    }

    /**
     * Selects and acquires the provider on the first entered container, and counts every entry after
     * that. Package-private rather than inlined into {@link #beforeAll}: it is also the seam this
     * module's own tests drive selection through, since a JUnit {@link ExtensionContext} is not something
     * a unit test can honestly construct (precedent: {@code KekropDatabase#openInternal}, package-private
     * for the same reason).
     *
     * <p>The entry is counted before selection runs, so a selection or acquisition failure still leaves
     * the count matched by the {@code afterAll} JUnit runs after a failed {@code beforeAll}; a failed
     * acquisition leaves no provider held ({@code DATABASE-TESTKIT-FIXTURE-7}).
     *
     * @throws KekropTestkitException if no candidate can serve ({@link TestDatabaseProviderSelector#select()})
     *                                or the selected provider cannot acquire; the provider's own failure
     *                                is rethrown unchanged, a failing release attached as suppressed
     */
    void acquireProvider() {
        activeContainers++;
        if (provider == null) {
            TestDatabaseProvider selected = newSelector().select();
            settings = acquireOrRelease(selected);
            provider = selected;
        }
    }

    /**
     * Acquires {@code selected}, and releases it again if that acquisition fails part way.
     *
     * <p>Release on a failed acquisition: {@code DATABASE-TESTKIT-FIXTURE-7}, {@code DATABASE-TESTKIT-FIXTURE-12}.
     *
     * <p>Package-private rather than inlined: it is also this module's own test seam for the branch
     * above, which is otherwise unreachable without a Docker daemon — of the two real providers, one
     * acquires nothing and never fails on close, and the other's failure needs a container to happen at
     * all (precedent: {@code KekropDatabase#openInternal}, package-private for the same reason).
     *
     * @param selected the provider the selector chose
     * @return the settings it acquired
     */
    static @NotNull ConnectionSettings acquireOrRelease(@NotNull TestDatabaseProvider selected) {
        try {
            return selected.acquire();
        } catch (RuntimeException failure) {
            try {
                selected.close();
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * The counterpart of {@link #acquireProvider()}; releases only when the last container has left. The
     * fixture forgets the provider and its settings even when the provider's {@code close()} throws, so a
     * released fixture always acquires afresh on its next use ({@code DATABASE-TESTKIT-FIXTURE-1}). For the
     * container mode the release leaves the JVM-wide container running.
     *
     * @throws RuntimeException whatever the provider's {@code close()} threw, after the fixture's state
     *                          was cleared
     */
    void releaseProvider() {
        if (activeContainers > 0) {
            activeContainers--;
        }
        if (activeContainers == 0 && provider != null) {
            try {
                provider.close();
            } finally {
                provider = null;
                settings = null;
            }
        }
    }

    /**
     * Resets the database and opens a fresh {@link KekropDatabase} for the test
     * ({@code DATABASE-TESTKIT-FIXTURE-15}): an equal fingerprint selects the data reset, a different or
     * missing record selects the full path (the whole {@code public} schema dropped and rebuilt by the
     * open), after which the new fingerprint is recorded.
     *
     * <p>The record is forgotten before the full path starts, so a failed rebuild never leaves a record
     * vouching for a half-built schema and the next test takes the full path again. No failure of the
     * fingerprint read or of the data reset falls back to the full path: the test fails instead.
     *
     * @param context the context of the test; the opened database is kept in this fixture's own store
     *                namespace of it, for {@link #database(ExtensionContext)} and the parameter resolver
     * @throws KekropTestkitException if {@link #beforeAll} never ran (a non-static registered field) or
     *                                no reset connection is open; if the fingerprint read, the data reset
     *                                or the full reset fails with a {@link SQLException} (the message
     *                                names the JDBC URL, the cause is attached); or if the fingerprint
     *                                taken after the open cannot be read, in which case the just-opened
     *                                database is closed first
     * @throws RuntimeException       whatever {@link KekropDatabase#open} throws, unchanged
     */
    @Override
    public void beforeEach(@NotNull ExtensionContext context) {
        ConnectionSettings acquired = settings;
        if (acquired == null) {
            throw new KekropTestkitException(notAcquiredMessage());
        }
        Connection reset = resetConnection;
        if (reset == null) {
            throw new KekropTestkitException(notAcquiredMessage());
        }
        SchemaState.Key key =
                new SchemaState.Key(acquired.jdbcUrl(), databaseName, tableNamePrefix);
        String recorded = SchemaState.record(key);
        boolean dataReset;
        try {
            dataReset =
                    recorded != null
                            && recorded.equals(SchemaState.fingerprint(reset, tableNamePrefix));
            if (dataReset) {
                SchemaState.truncateData(reset, tableNamePrefix);
            } else {
                // Forgotten before the rebuild: a failed rebuild must never leave a record that
                // vouches
                // for a half-built schema.
                SchemaState.forget(key);
                SchemaReset.resetPublicSchema(reset);
            }
        } catch (SQLException e) {
            throw new KekropTestkitException(
                    "Could not reset the 'public' schema of "
                            + acquired.jdbcUrl()
                            + ": "
                            + e.getMessage(),
                    e);
        }
        KekropDatabase database =
                isContainerMode()
                        ? KekropDatabase.open(
                                RetryingDataSource.over(acquired), configFor(acquired))
                        : KekropDatabase.open(configFor(acquired));
        if (!dataReset) {
            try {
                SchemaState.store(key, SchemaState.fingerprint(reset, tableNamePrefix));
            } catch (SQLException e) {
                // The database is open under its name: release it so the failure does not also
                // leave a
                // duplicate-name registration behind for the next test.
                database.close();
                throw new KekropTestkitException(
                        "Could not read the schema fingerprint of "
                                + acquired.jdbcUrl()
                                + ": "
                                + e.getMessage(),
                        e);
            }
        }
        context.getStore(namespace).put(DATABASE_KEY, database);
    }

    /**
     * Closes the database {@link #beforeEach} opened for the test and removes it from the store, which
     * deregisters its name so the next test can open under the same one. Does nothing when no database
     * is open, as after a {@code beforeEach} that failed before the open.
     *
     * @param context the context of the test
     */
    @Override
    public void afterEach(@NotNull ExtensionContext context) {
        KekropDatabase database =
                context.getStore(namespace).remove(DATABASE_KEY, KekropDatabase.class);
        if (database != null) {
            database.close();
        }
    }

    @Override
    public boolean supportsParameter(
            @NotNull ParameterContext parameterContext, @NotNull ExtensionContext extensionContext)
            throws ParameterResolutionException {
        return parameterContext.getParameter().getType() == KekropDatabase.class;
    }

    @Override
    public @NotNull Object resolveParameter(
            @NotNull ParameterContext parameterContext, @NotNull ExtensionContext extensionContext)
            throws ParameterResolutionException {
        KekropDatabase database =
                extensionContext.getStore(namespace).get(DATABASE_KEY, KekropDatabase.class);
        if (database == null) {
            // Reached by the two injection points this fixture deliberately does not support (see
            // the
            // class Javadoc): a test-class constructor and a @BeforeAll method, both of which run
            // before
            // beforeEach has opened anything. The message names both, and why, rather than
            // reporting a
            // bare "not resolvable".
            throw new ParameterResolutionException(
                    "KekropDatabaseExtension has not opened a database at this point: a KekropDatabase "
                            + "parameter is resolvable only on a @Test/@BeforeEach/@AfterEach parameter - "
                            + "not on a test-class constructor and not on @BeforeAll, because the database "
                            + "is opened per test, after the test instance has been constructed.");
        }
        return database;
    }

    /**
     * The candidate providers, <b>in the automatic rule's fixed order</b>: the explicitly named
     * database first, the Testcontainers-started one second. The order is the whole rule — naming a
     * database is a deliberate act (the CI path and the shared-stand path) and must win over a container
     * the testkit would start on its own.
     *
     * <p>Mode narrowing: {@code DATABASE-TESTKIT-MODES-5}.
     *
     * <p>Package-private rather than private: it is the seam this module's own tests read the resulting
     * list through, the same sanctioned route {@link #acquireOrRelease} takes. Opening the list up for
     * <i>injection</i> stays rejected — reading what was built is not the same as letting a
     * caller replace it.
     */
    @NotNull
    List<TestDatabaseProvider> candidates() {
        List<TestDatabaseProvider> injected = candidatesOverride;
        if (injected != null) {
            return injected;
        }
        return switch (mode) {
            case AUTOMATIC ->
                    List.of(
                            environmentProvider(),
                            new TestcontainersDatabaseProvider(containerImage));
            case ENVIRONMENT -> List.of(environmentProvider());
            case TESTCONTAINERS -> List.of(new TestcontainersDatabaseProvider(containerImage));
        };
    }

    /**
     * @return mode 1's provider, over the bindings this fixture was built with
     * @throws KekropTestkitException if no JDBC URL binding exists — unreachable from {@link
     *                                #candidates()}, whose {@link TestDatabaseMode#TESTCONTAINERS} arm is
     *                                the only one that may have none and never calls this. Stated as a
     *                                guard rather than left implicit: the invariant lives in {@link
     *                                Builder#build()}, one file away from the field it constrains
     */
    private @NotNull EnvironmentDatabaseProvider environmentProvider() {
        EnvironmentDatabaseProvider.Binding url = jdbcUrl;
        if (url == null) {
            throw new KekropTestkitException(
                    "This fixture has no JDBC URL binding, so the '"
                            + EnvironmentDatabaseProvider.ID
                            + "' mode cannot be built. Only a fixture pinned to "
                            + "mode(TestDatabaseMode.TESTCONTAINERS) is allowed to omit "
                            + "jdbcUrlVariable(...).");
        }
        return new EnvironmentDatabaseProvider(url, user, password, environment);
    }

    /**
     * The selector over {@link #candidates()}, carrying a note about the mode pin when one is in force so
     * a failure never hides the reason a mode was skipped.
     *
     * <p>Package-private for the same reason as {@link #candidates()}: a JUnit {@link ExtensionContext}
     * is not something a unit test can honestly construct, so selection is driven through here.
     */
    @NotNull
    TestDatabaseProviderSelector newSelector() {
        return new TestDatabaseProviderSelector(candidates(), modeNote());
    }

    /**
     * @return the line the selector prints when nothing could serve and a mode was pinned, or {@code
     *         null} under {@link TestDatabaseMode#AUTOMATIC}, where the candidate list already is every
     *         mode there is and there is nothing to explain
     */
    private @Nullable String modeNote() {
        if (mode == TestDatabaseMode.AUTOMATIC) {
            return null;
        }
        return "Only this mode was tried: the fixture pinned it with mode(TestDatabaseMode."
                + mode
                + "). Drop that call to let the testkit choose automatically (an explicitly named "
                + "database first, a Testcontainers-started one second).";
    }

    /**
     * Builds the {@link KekropDatabaseConfig} this fixture opens with: the acquired settings, the
     * caller's own database name and table-name prefix, and the framework's own documented defaults for
     * everything else. {@code dialect} is left {@code null} so {@code DialectResolver} auto-selects the
     * one dialect on the test classpath, which is what a consuming test module actually has.
     *
     * <p><b>{@code schemaChanges} is explicitly {@link SchemaChangesMode#AUTO}, never
     * {@link KekropDatabaseConfig#DEFAULT_SCHEMA_CHANGES}.</b> This fixture exists to open a throwaway
     * database against a fresh Testcontainers instance or an explicitly-acquired test database — never
     * one holding data nobody can afford to lose, exactly the database {@code STRICT}'s consent
     * requirement protects. Naming {@code AUTO} explicitly here is itself the opt-in that {@code STRICT}
     * demands, made once, in this fixture's own published contract, rather than left to every
     * consumer's test classpath to rediscover.
     */
    private @NotNull KekropDatabaseConfig configFor(@NotNull ConnectionSettings acquired) {
        return new KekropDatabaseConfig(
                acquired.jdbcUrl(),
                acquired.user(),
                acquired.password(),
                null,
                databaseName,
                tableNamePrefix,
                KekropDatabaseConfig.DEFAULT_POOL_SIZE,
                KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                SchemaChangesMode.AUTO);
    }

    private static @NotNull String notAcquiredMessage() {
        return "KekropDatabaseExtension has no database: its beforeAll callback never ran. Declare the "
                + "field as 'static' - a non-static @RegisterExtension field receives only the per-test "
                + "callbacks, so the provider is never selected.";
    }

    /**
     * Collects the fixture's parameters. Every value is optional except {@link
     * #jdbcUrlVariable(String)}: the testkit imposes no environment-variable naming of its own, so there
     * is no name it could fall back to. The one exception is a fixture pinned to {@link
     * TestDatabaseMode#TESTCONTAINERS} through {@link #mode(TestDatabaseMode)} — it never reads a
     * variable, so requiring a name would only make the caller invent one, and there {@link
     * #jdbcUrlVariable(String)} is optional too.
     *
     * <p>Without calls the builder starts from the framework's defaults ({@code
     * DATABASE-TESTKIT-BUILDER-5}). Every setter throws {@link NullPointerException} for a {@code null}
     * argument.
     */
    public static final class Builder {

        private @NotNull EnvironmentDatabaseProvider.EnvironmentLookup environment = System::getenv;
        private @NotNull String databaseName = KekropDatabaseConfig.DEFAULT_NAME;
        private @NotNull String tableNamePrefix = KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX;
        private @NotNull TestDatabaseMode mode = TestDatabaseMode.AUTOMATIC;

        private @NotNull String containerImage = TestcontainersDatabaseProvider.DEFAULT_IMAGE;
        private @Nullable List<TestDatabaseProvider> candidatesOverride;

        private @Nullable String jdbcUrlVariable;
        private @Nullable String jdbcUrlDefault;
        private @Nullable String userVariable;
        private @Nullable String userDefault;
        private @Nullable String passwordVariable;
        private @Nullable String passwordDefault;

        private Builder() {}

        /**
         * @param variable the environment variable carrying the JDBC URL, e.g. {@code MYAPP_IT_JDBC_URL}
         * @return this builder
         */
        public @NotNull Builder jdbcUrlVariable(@NotNull String variable) {
            this.jdbcUrlVariable = Objects.requireNonNull(variable, "variable");
            return this;
        }

        /**
         * @param url the JDBC URL to use when that variable is unset — typically the local development
         *            recipe's own address, so a developer needs no environment at all
         * @return this builder
         */
        public @NotNull Builder jdbcUrlDefault(@NotNull String url) {
            this.jdbcUrlDefault = Objects.requireNonNull(url, "url");
            return this;
        }

        /**
         * @param variable the environment variable carrying the database user
         * @return this builder
         */
        public @NotNull Builder userVariable(@NotNull String variable) {
            this.userVariable = Objects.requireNonNull(variable, "variable");
            return this;
        }

        /**
         * @param user the database user to use when that variable is unset
         * @return this builder
         */
        public @NotNull Builder userDefault(@NotNull String user) {
            this.userDefault = Objects.requireNonNull(user, "user");
            return this;
        }

        /**
         * @param variable the environment variable carrying the password
         * @return this builder
         */
        public @NotNull Builder passwordVariable(@NotNull String variable) {
            this.passwordVariable = Objects.requireNonNull(variable, "variable");
            return this;
        }

        /**
         * @param password the password to use when that variable is unset
         * @return this builder
         */
        public @NotNull Builder passwordDefault(@NotNull String password) {
            this.passwordDefault = Objects.requireNonNull(password, "password");
            return this;
        }

        /**
         * Overrides where variables are read from; defaults to the process environment.
         *
         * @param environment the lookup to read named variables through
         * @return this builder
         */
        public @NotNull Builder environment(
                @NotNull EnvironmentDatabaseProvider.EnvironmentLookup environment) {
            this.environment = Objects.requireNonNull(environment, "environment");
            return this;
        }

        /**
         * @param name the registry name the {@code KekropDatabase} opens; defaults to {@link
         *             KekropDatabaseConfig#DEFAULT_NAME}
         * @return this builder
         */
        public @NotNull Builder databaseName(@NotNull String name) {
            this.databaseName = Objects.requireNonNull(name, "name");
            return this;
        }

        /**
         * @param prefix the runtime table-name prefix; defaults to {@link
         *               KekropDatabaseConfig#DEFAULT_TABLE_NAME_PREFIX}. An explicitly empty prefix
         *               carries the framework's own meaning — it disables orphan-table dropping; see
         *               {@code KekropDatabaseConfig#tableNamePrefix()}
         * @return this builder
         */
        public @NotNull Builder tableNamePrefix(@NotNull String prefix) {
            this.tableNamePrefix = Objects.requireNonNull(prefix, "prefix");
            return this;
        }

        /**
         * Pins which of the testkit's modes may serve, overriding the automatic rule.
         *
         * <p>Needed rarely, and for one shape of problem: Testcontainers arriving transitively into a
         * project whose run is meant to reach a shared database, or the reverse. See {@link
         * TestDatabaseMode} for why the automatic rule cannot decide that case on its own.
         *
         * @param mode the only mode to try, or {@link TestDatabaseMode#AUTOMATIC} for the automatic
         *             order (the default)
         * @return this builder
         */
        public @NotNull Builder mode(@NotNull TestDatabaseMode mode) {
            this.mode = Objects.requireNonNull(mode, "mode");
            return this;
        }

        /**
         * Overrides the docker image the Testcontainers mode starts.
         *
         * <p>Defaults to {@link TestcontainersDatabaseProvider#DEFAULT_IMAGE} — an exact tag, matching
         * this repository's own rig and CI service, never a floating one. Override it when your project
         * runs a different PostgreSQL version than the framework pins, or an image that merely speaks
         * PostgreSQL ({@code pgvector}, {@code postgis}, an internal mirror): the testkit declares the
         * image a PostgreSQL substitute rather than refusing anything not literally named {@code
         * postgres}.
         *
         * <p>It must carry a <b>non-empty tag or digest</b> ({@code name:tag}, {@code name@sha256:...}).
         * That is not this module judging which image is right — it is requiring that a choice was made:
         * a bare {@code postgres} is resolved by docker as the floating {@code :latest}, which is the one
         * thing the exact default exists to avoid, and a delimiter with nothing after it
         * ({@code postgres:}, {@code postgres@}) names no image at all. Refused at {@link #build()}.
         *
         * @param image the docker image, e.g. {@code postgres:17-alpine}; never blank, and always
         *              carrying a real tag or digest
         * @return this builder
         */
        public @NotNull Builder containerImage(@NotNull String image) {
            this.containerImage = Objects.requireNonNull(image, "image");
            return this;
        }

        /**
         * Replaces the provider list the selector chooses from. Package-private: the seam this module's
         * own tests reach a container-mode fixture through without Docker.
         */
        @NotNull
        Builder candidates(@NotNull List<TestDatabaseProvider> providers) {
            this.candidatesOverride = List.copyOf(Objects.requireNonNull(providers, "providers"));
            return this;
        }

        /**
         * @return the configured fixture
         * @throws KekropTestkitException if no JDBC URL variable was named — unless the fixture is pinned
         *                                to {@link TestDatabaseMode#TESTCONTAINERS}, which reads no
         *                                variable and so requires none; if a default was supplied for a
         *                                value whose variable was not — for <b>any</b> of the three
         *                                pairs, mode pin or not, since a default nothing can override is
         *                                incoherent under every mode; if {@link #containerImage(String)}
         *                                was given a blank value, or an image reference naming no
         *                                concrete tag or digest — a bare name (docker resolves it as the
         *                                floating {@code :latest}) or a delimiter with nothing usable
         *                                after it; or if a password variable was named
         *                                without a user variable — a password is only ever sent together
         *                                with a user, so such a configuration cannot work
         */
        public @NotNull KekropDatabaseExtension build() {
            // FIRST, and unconditionally - before the mode-dependent check below.
            // All three value pairs (URL, user, password) are checked by requireVariableForDefault:
            // a
            // default with no variable beside it is refused under every mode, including a
            // TESTCONTAINERS
            // pin. The URL pair is checked here, before the "a variable is required" check below,
            // because
            // that check is the one thing a TESTCONTAINERS pin switches off and so cannot refuse
            // it.
            // This stays coherent with what the module deliberately does NOT refuse:
            // jdbcUrlVariable(...)
            // alone under a TESTCONTAINERS pin is a setting THIS RUN ignores and stays legitimate,
            // while
            // a default with no variable at all is incoherent under every mode - dropping the pin
            // does
            // not rescue it, it only changes which check refuses it.
            requireVariableForDefault(
                    jdbcUrlVariable, jdbcUrlDefault, "jdbcUrlDefault", "jdbcUrlVariable");
            if (jdbcUrlVariable == null && mode != TestDatabaseMode.TESTCONTAINERS) {
                // Required for every mode that can consult the environment at all - which is all of
                // them
                // except a fixture pinned to TESTCONTAINERS, where no variable would ever be read
                // and
                // demanding one would only make the caller invent a name to satisfy a check.
                throw new KekropTestkitException(
                        "KekropDatabaseExtension.builder() requires jdbcUrlVariable(...): the testkit "
                                + "imposes no environment-variable naming of its own, so it has no name "
                                + "to fall back to. Name the variable your own project uses, for example "
                                + "jdbcUrlVariable(\"MYAPP_IT_JDBC_URL\") - or pin "
                                + "mode(TestDatabaseMode.TESTCONTAINERS) if this fixture should always "
                                + "start its own container and never consult the environment.");
            }
            if (containerImage.isBlank()) {
                // Checked here as well as in TestcontainersDatabaseProvider's own constructor: that
                // one
                // is the type's own boundary guard, this one is what makes the mistake surface at
                // build() - where the caller wrote it - rather than at the first beforeAll
                // callback.
                throw new KekropTestkitException(
                        "KekropDatabaseExtension.builder().containerImage(...) must not be blank. Leave "
                                + "it unset to get the testkit's own pin ("
                                + TestcontainersDatabaseProvider.DEFAULT_IMAGE
                                + "), or name a real "
                                + "image tag.");
            }
            if (TestcontainersDatabaseProvider.isUnpinnedImage(containerImage)) {
                // The rule itself lives on TestcontainersDatabaseProvider (one source, so the two
                // sites
                // cannot drift); the message is this site's own, naming the setter the caller
                // actually
                // wrote. Refusing an untagged reference is not this module judging WHICH image is
                // right -
                // that stays the consumer's call - it is requiring that a choice was made at all,
                // since
                // docker resolves a bare name as the floating ':latest' the exact default exists to
                // avoid.
                throw new KekropTestkitException(
                        "KekropDatabaseExtension.builder().containerImage(\""
                                + containerImage
                                + "\") names no tag and no digest: a bare name is resolved by docker as "
                                + "the floating ':latest' - exactly what the testkit's own exact default "
                                + "exists to avoid - and a delimiter with nothing after it names no "
                                + "image at all. Name a tag (\"postgres:18.4-alpine\") or a digest "
                                + "(\"postgres@sha256:<digest>\"), or leave containerImage(...) unset to "
                                + "get "
                                + TestcontainersDatabaseProvider.DEFAULT_IMAGE
                                + ".");
            }
            requireVariableForDefault(userVariable, userDefault, "userDefault", "userVariable");
            requireVariableForDefault(
                    passwordVariable, passwordDefault, "passwordDefault", "passwordVariable");
            if (passwordVariable != null && userVariable == null) {
                // A password without a user is not merely unusual, it is unusable: both connect
                // paths
                // this fixture feeds - ConnectionSettings.openConnection() and
                // kekrop-database-core's
                // ConnectionPool - branch on user != null and drop the password entirely when there
                // is
                // none. Accepting the configuration would mean reading a variable and throwing its
                // value away, and the fail-fast message would not even name it. This module refuses
                // a
                // configuration that cannot work, the same way requireVariableForDefault above
                // does.
                throw new KekropTestkitException(
                        "KekropDatabaseExtension.builder().passwordVariable(...) was given without "
                                + "userVariable(...): a password can only be sent together with a user, "
                                + "so this password would be read and then discarded. Name the user "
                                + "variable too, or drop passwordVariable(...) if the credentials are "
                                + "carried inside the JDBC URL itself.");
            }
            String urlVariable = jdbcUrlVariable;
            return new KekropDatabaseExtension(
                    (urlVariable != null)
                            ? new EnvironmentDatabaseProvider.Binding(urlVariable, jdbcUrlDefault)
                            : null,
                    (userVariable != null)
                            ? new EnvironmentDatabaseProvider.Binding(userVariable, userDefault)
                            : null,
                    (passwordVariable != null)
                            ? new EnvironmentDatabaseProvider.Binding(
                                    passwordVariable, passwordDefault)
                            : null,
                    environment,
                    databaseName,
                    tableNamePrefix,
                    mode,
                    containerImage,
                    candidatesOverride);
        }

        /**
         * A default with no variable beside it can never be overridden, which is a configuration mistake
         * rather than a deliberate constant: the caller almost certainly meant to name the variable too,
         * and silently accepting it would produce a fixture that ignores the environment without saying
         * so.
         */
        private static void requireVariableForDefault(
                @Nullable String variable,
                @Nullable String value,
                @NotNull String defaultSetter,
                @NotNull String variableSetter) {
            if (value != null && variable == null) {
                throw new KekropTestkitException(
                        "KekropDatabaseExtension.builder()."
                                + defaultSetter
                                + "(...) was given without "
                                + variableSetter
                                + "(...): a default with no variable beside it can never "
                                + "be overridden from the environment. Name the variable too.");
            }
        }
    }
}

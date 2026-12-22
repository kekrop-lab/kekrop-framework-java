package org.kekrop.database.core;

import java.net.URL;
import java.security.CodeSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.changelog.ChangeLog;
import org.kekrop.database.core.changelog.ChangeLogRegistry;
import org.kekrop.database.core.changelog.ChangeLogRunner;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.connection.ConnectionCallback;
import org.kekrop.database.core.connection.ConnectionPool;
import org.kekrop.database.core.connection.TransactionContext;
import org.kekrop.database.core.crud.CrudExecutor;
import org.kekrop.database.core.crud.TableController;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.dialect.DialectResolver;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.KekropEntityRegistrar;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.database.core.raw.RawExecutor;
import org.kekrop.database.core.schema.EnumColumnValidator;
import org.kekrop.database.core.schema.SchemaReconciler;
import org.kekrop.logger.KekropLogger;

/**
 * The framework's database entry point ({@code DATABASE-CORE-DATABASE-1}), with no extra facade:
 * {@link #open(KekropDatabaseConfig)}, {@link #open(DataSource, KekropDatabaseConfig)}, {@link
 * #get(String)}, {@link #get()}, {@link #close}, {@link #table(Class)}, the transaction primitives
 * ({@link #transaction(Supplier)}/{@link #transaction(Runnable)}, the joinable pair {@link
 * #joinableTransaction(Supplier)}/{@link #joinableTransaction(Runnable)} and the read-only {@link
 * #isTransactionBound()}), the raw lane ({@link #query}/{@link #queryAs}/{@link #execute}), and the call
 * targets of the handler-generated contract methods ({@link #save(KekropEntity)}, {@link
 * #delete(KekropEntity)}, {@link #deleteIfExists(KekropEntity)}), plus the accessors {@link #config()}
 * and {@link #dialect()} and the execution point {@link #withConnection}; the last two serve
 * framework-internal collaborators, application code does not need them.
 *
 * <p>An instance is registered under its {@link KekropDatabaseConfig#name()} from {@code open(...)}
 * until {@link #close}. An injected {@link DataSource} is never closed by this class.
 *
 * <p>Registry: {@code DATABASE-CORE-DATABASE-1}.
 *
 * <p>Registrar discovery: {@code DATABASE-CORE-REGISTRY-13}, {@code DATABASE-CORE-REGISTRY-15}.
 *
 * <p>Dialect wiring: {@code DATABASE-CORE-OPEN-1}.
 *
 * <p>Pool ownership: {@code DATABASE-CORE-DATABASE-7}.
 *
 * <p>Schema reconciliation at open: {@code DATABASE-CORE-OPEN-2}.
 *
 * <p>Enum scan at open: {@code DATABASE-CORE-OPEN-6}.
 *
 * <p>Server version guard: {@code DATABASE-CORE-OPEN-3}.
 */
public final class KekropDatabase implements AutoCloseable {

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropDatabase.class);

    private static final Map<String, KekropDatabase> REGISTRY = new ConcurrentHashMap<>();

    /**
     * The once-per-JVM latch guarding registrar discovery-and-invocation: the FIRST {@link #open} call
     * in this JVM triggers it, every subsequent one does not, so a repeated {@code open} never
     * re-registers the same entity classes into {@link EntityRegistry} (which would fail on its
     * duplicate-registration guard).
     *
     * <p>Guarded exclusively by {@code synchronized} on {@link #invokeGeneratedRegistrarOnce}, which
     * makes the latch a <b>completion barrier</b>, not merely an "attempt started" flag: a second,
     * concurrent {@code open(...)} blocks on the monitor until the first call has fully returned (every
     * discovered provider invoked, or zero found), so it can never observe a registry only partially
     * populated by an in-flight registration on another thread. A plain {@code compareAndSet} flag
     * would serialize only the decision to invoke, letting a racing {@code open(...)} proceed into
     * {@link #reconcileSchema} (which reads {@link EntityRegistry#all}) while registration was still
     * running.
     */
    private static boolean registrarInvoked = false;

    /**
     * The FIRST attempt's failure, or {@code null} if that attempt succeeded (or none has run yet) —
     * {@link #registrarInvoked} alone records that an attempt HAPPENED, not whether it SUCCEEDED. A
     * failed provider's {@code registerAll} leaves {@link EntityRegistry} only partially populated, and
     * a provider failing after an earlier one already registered is why the failure is sticky for the
     * whole batch, not merely for the provider that threw ({@code DATABASE-CORE-REGISTRY-16}). Once
     * set, every later {@link #invokeGeneratedRegistrarOnce} call fails fast, pointing at this original
     * cause — never a second, silently partial attempt.
     */
    private static @Nullable RuntimeException registrarFailure = null;

    private final @NotNull Dialect dialect;
    private final @NotNull KekropDatabaseConfig config;
    private final @NotNull TransactionContext transactionContext;

    /**
     * The core-owned {@link ConnectionPool} to close on {@link #close}, or {@code null} for an injected
     * {@link DataSource} this instance never owns. Carrying the pool reference itself — rather than an
     * {@code ownsDataSource} boolean plus a {@code (ConnectionPool) dataSource} cast in {@link #close}
     * — makes ownership structurally typed: no downcast, so no {@link ClassCastException}.
     */
    private final @Nullable ConnectionPool ownedPool;

    /**
     * The shared CRUD executor — one per open {@code KekropDatabase}, backing {@link
     * #table(Class)}. Built once at construction from this instance's own {@link #dialect}, {@link
     * #transactionContext} and {@link KekropDatabaseConfig#tableNamePrefix()}.
     */
    private final @NotNull CrudExecutor crudExecutor;

    /**
     * The shared raw-lane executor — one per open {@code KekropDatabase}, backing {@link
     * #query}/{@link #queryAs}/{@link #execute}. Built once at construction from this instance's own
     * {@link #transactionContext}; unlike {@link #crudExecutor} it needs no {@link Dialect} — the raw
     * lane runs whatever SQL the caller wrote, verbatim.
     */
    private final @NotNull RawExecutor rawExecutor;

    private KekropDatabase(
            @NotNull DataSource dataSource,
            @NotNull Dialect dialect,
            @NotNull KekropDatabaseConfig config,
            @Nullable ConnectionPool ownedPool) {
        this.dialect = dialect;
        this.config = config;
        this.transactionContext = new TransactionContext(dataSource);
        this.ownedPool = ownedPool;
        this.crudExecutor = new CrudExecutor(dialect, transactionContext, config.tableNamePrefix());
        this.rawExecutor = new RawExecutor(transactionContext);
    }

    /**
     * Opens a database using a core-owned {@link ConnectionPool} sized and pointed per {@code
     * config}, then delegates to {@link #open(DataSource, KekropDatabaseConfig)}. {@link #close} closes
     * that pool; if the open fails, the pool is closed before the exception propagates.
     *
     * @param config the connection/dialect/pool configuration this database opens against
     * @return the newly opened, registered database
     * @throws KekropDatabaseException on registrar-discovery failure (a previous attempt's
     *                                 sticky failure in this JVM, or a provider's {@code registerAll}
     *                                 throwing on this attempt; see {@link
     *                                 #invokeGeneratedRegistrarOnce(ClassLoader)}), on dialect resolution
     *                                 failure (see {@link DialectResolver#resolve(String)}), on a server
     *                                 major-version mismatch, on change-log or schema reconciliation
     *                                 failure ({@link ChangeLogRunner}, {@link SchemaReconciler}), on an
     *                                 unknown stored enum value ({@link EnumColumnValidator}), or if a
     *                                 database is already open under {@code config.name()}
     * @throws NullPointerException    if {@code config} is {@code null}
     */
    public static @NotNull KekropDatabase open(@NotNull KekropDatabaseConfig config) {
        Objects.requireNonNull(config, "config");
        // The pool's metrics are tagged pool=config.name, so two named databases open in the same
        // JVM
        // report distinguishable connection-pool series (see the ConnectionPool Javadoc,
        // "Metrics").
        ConnectionPool pool =
                new ConnectionPool(
                        config.url(),
                        config.user(),
                        config.password(),
                        config.poolSize(),
                        config.name());
        return openInternal(pool, config, pool);
    }

    /**
     * Opens a database against an injected {@link DataSource} — the production-grade-pooling seam:
     * the app supplies e.g. a HikariCP-backed {@link DataSource} it owns and manages independently
     * of this database's lifecycle. {@link #close} never closes this {@link DataSource}.
     *
     * @param dataSource the caller-owned data source to open this database against
     * @param config     the dialect/name/table-name-prefix configuration this database opens against
     *                   (the pool-sizing members are unused on this path)
     * @return the newly opened, registered database
     * @throws KekropDatabaseException on registrar-discovery failure (a previous attempt's
     *                                 sticky failure in this JVM, or a provider's {@code registerAll}
     *                                 throwing on this attempt; see {@link
     *                                 #invokeGeneratedRegistrarOnce(ClassLoader)}), on dialect resolution
     *                                 failure (see {@link DialectResolver#resolve(String)}), on a server
     *                                 major-version mismatch, on change-log or schema reconciliation
     *                                 failure ({@link ChangeLogRunner}, {@link SchemaReconciler}), on an
     *                                 unknown stored enum value ({@link EnumColumnValidator}), or if a
     *                                 database is already open under {@code config.name()}
     * @throws NullPointerException    if {@code dataSource} or {@code config} is {@code null}
     */
    public static @NotNull KekropDatabase open(
            @NotNull DataSource dataSource, @NotNull KekropDatabaseConfig config) {
        Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(config, "config");
        return openInternal(dataSource, config, null);
    }

    /**
     * Shared open path for both public overloads. {@code ownedPool} is decided by which overload the
     * caller went through, not by inspecting {@code dataSource} — {@link ConnectionPool} is a public
     * class with a public constructor, so an application can hand one to {@link #open(DataSource,
     * KekropDatabaseConfig)} itself (e.g. shared across two databases); only the {@link
     * #open(KekropDatabaseConfig)} path builds and therefore owns its pool, and it
     * is that same pool instance — not a boolean flag — that is threaded through as {@code ownedPool}.
     *
     * <p><b>Fails fast on a duplicate name before any side effect</b> ({@code DATABASE-CORE-OPEN-8}).
     * The cheap, in-memory {@code REGISTRY} membership check runs first — before schema reconciliation
     * ever borrows a connection and runs DDL against a live database — so an {@code open(...)} doomed by
     * a duplicate name never has that side effect at all. The subsequent {@code putIfAbsent} stays the
     * authoritative, atomic check for the genuine race between two concurrent {@code open(...)} calls
     * under the same name; this early check only short-circuits the common, non-racing case.
     *
     * <p><b>Never leaks the owned pool on a failed open.</b> Once
     * {@code ownedPool} exists ({@link #open(KekropDatabaseConfig)}), any {@link RuntimeException} from
     * this method's body — schema reconciliation failing after having lazily opened a physical connection
     * to borrow, or the {@code putIfAbsent} race below — closes it before rethrowing, so a failed {@code
     * open(cfg)} never leaves a physical connection open with nothing left holding a reference to it. An
     * injected {@link DataSource} ({@code ownedPool == null}) is never touched here — its lifecycle
     * stays with whoever supplied it, exactly as on the success path.
     *
     * <p>Package-private rather than {@code private}: also a test seam (precedent: {@code
     * SchemaReconciler}'s/{@code DialectResolver}'s package-private overloads) letting {@code
     * KekropDatabaseTest} observe an explicitly-constructed {@link ConnectionPool} after a failed open,
     * which the public {@link #open(KekropDatabaseConfig)} does not expose on failure.
     */
    static @NotNull KekropDatabase openInternal(
            @NotNull DataSource dataSource,
            @NotNull KekropDatabaseConfig config,
            @Nullable ConnectionPool ownedPool) {
        try {
            invokeGeneratedRegistrarOnce();
            Dialect dialect = DialectResolver.resolve(config.dialect());
            requireNotAlreadyOpen(config.name());
            reconcileSchema(dialect, dataSource, config);
            KekropDatabase database = new KekropDatabase(dataSource, dialect, config, ownedPool);

            KekropDatabase previous = REGISTRY.putIfAbsent(config.name(), database);
            if (previous != null) {
                throw alreadyOpenException(config.name());
            }
            return database;
        } catch (RuntimeException e) {
            if (ownedPool != null) {
                ownedPool.closeAll();
            }
            throw e;
        }
    }

    /**
     * Discovers every {@link KekropEntityRegistrar} provider via {@link #applicationClassLoader} and
     * invokes each one, once per JVM. Delegates to {@link #invokeGeneratedRegistrarOnce(ClassLoader)} —
     * see that method's Javadoc for the latch, discovery and all-or-nothing contract.
     */
    private static synchronized void invokeGeneratedRegistrarOnce() {
        invokeGeneratedRegistrarOnce(applicationClassLoader());
    }

    /**
     * The class loader registrar discovery is pinned to, deliberately, rather than left implicit:
     * the entity classes and the generated registrars live on the application classpath, the same
     * one {@code KekropDatabase} itself was loaded from — never the thread context class loader (an
     * embedding application may repoint that per-thread) and never the bootstrap/system class loader
     * (wrong on a modular or app-server classpath).
     */
    private static @NotNull ClassLoader applicationClassLoader() {
        return KekropDatabase.class.getClassLoader();
    }

    /**
     * Discovers every {@link KekropEntityRegistrar} provider via {@code loader} and invokes each one.
     * Guarded by {@link #registrarInvoked} under {@code synchronized}: only the very first call across
     * this method's lifetime (i.e. the first {@code open(...)} in the JVM) does anything; every later call
     * is a no-op, so a second, independent {@code open(...)} — even under a different {@link
     * KekropDatabaseConfig#name()} — never re-registers the same entity classes. Because the whole method
     * body is {@code synchronized}, this is a <b>completion</b> barrier: a concurrent caller blocks until
     * the first call has entirely finished (every discovered provider invoked, or zero found) before it
     * can observe {@link #registrarInvoked} at all — see the field Javadoc.
     *
     * <p>Runs BEFORE schema reconciliation ({@link #reconcileSchema}), which reads {@link
     * EntityRegistry#all()} — every provider must have populated the registry before reconciliation ever
     * looks at it.
     *
     * <p><b>Zero discovered providers is tolerated</b> (logged as a warning, see {@link
     * #zeroProvidersWarning()}, never thrown): a raw-lane-only application (no {@code @Table} entity
     * processed by the kekrop build) is a legitimate configuration. Misuse of an unprocessed entity
     * class surfaces lazily, through the {@code EntityRegistry#metaOf}/{@code #accessOf} fail-fast
     * ("not processed by the kekrop build?").
     *
     * <p><b>Every discovered provider is invoked, not only the first.</b> A provider that does not fit
     * the {@link KekropEntityRegistrar} contract (missing class, no public no-arg constructor, a
     * throwing constructor) fails at the {@link ServiceLoader} level with its own {@link
     * java.util.ServiceConfigurationError}, deliberately not re-wrapped, so the failure is addressed at
     * the layer that detected it.
     *
     * <p><b>All-or-nothing across providers.</b> A provider whose {@code registerAll()} throws fails the
     * whole batch: {@link ServiceLoader} discovery order is unspecified, so a provider failing after an
     * earlier one already registered can leave {@link EntityRegistry} only partially populated — why the
     * failure recorded in {@link #registrarFailure} is sticky for the whole JVM.
     *
     * <p><b>Package-private test seam:</b> {@code loader} lets a test serve a test-scoped {@code
     * META-INF/services} registration through a purpose-built {@link ClassLoader} and so exercise the
     * multi-provider, zero-provider and throwing-provider cases directly. A real registration on the
     * module's shared test classpath would leak into every other test that calls {@code open(...)} in
     * the same JVM.
     *
     * @param loader the class loader to discover {@link KekropEntityRegistrar} providers through, never
     *               {@code null}
     * @throws KekropDatabaseException if a PREVIOUS attempt (in this JVM) already failed (see {@link
     *                                 #registrarFailure}); a {@link RuntimeException} a provider's
     *                                 {@code registerAll()} throws (e.g. {@code EntityRegistry}'s
     *                                 duplicate-registration guard) propagates unwrapped
     * @throws java.util.ServiceConfigurationError if a provider is malformed, see above
     */
    static synchronized void invokeGeneratedRegistrarOnce(@NotNull ClassLoader loader) {
        if (registrarInvoked) {
            if (registrarFailure != null) {
                throw new KekropDatabaseException(
                        "The generated registrar's first registration attempt (in this JVM) failed — "
                                + "EntityRegistry may be only partially populated, so no further open(...) "
                                + "is attempted; see the cause for the original failure.",
                        registrarFailure);
            }
            return;
        }
        try {
            registrarInvoked = true;
            invokeDiscoveredRegistrars(discoverRegistrarProviders(loader));
        } catch (RuntimeException e) {
            registrarFailure = e;
            throw e;
        }
    }

    /**
     * One discovered {@link KekropEntityRegistrar} provider (diagnostic), captured once at
     * discovery time so its identity (class name, best-effort code source) is known and loggable both
     * before and after invocation, independent of {@code registerAll}'s own outcome.
     */
    private record DiscoveredRegistrarProvider(
            @NotNull String providerClassName,
            @Nullable String codeSource,
            @NotNull KekropEntityRegistrar instance) {}

    /**
     * Materializes every {@link KekropEntityRegistrar} provider {@link ServiceLoader#load(Class,
     * ClassLoader)} discovers via {@code loader}, eagerly, into a diagnostic-carrying list. Deliberately
     * NOT wrapped in a {@code try}/{@code catch} for {@link java.util.ServiceConfigurationError} (unlike
     * {@code DialectResolver#resolve(String)}'s identical-looking materialization loop) — see {@link
     * #invokeGeneratedRegistrarOnce(ClassLoader)}'s own Javadoc for why a malformed provider is
     * deliberately left to fail with {@link ServiceLoader}'s own message.
     */
    private static @NotNull List<@NotNull DiscoveredRegistrarProvider> discoverRegistrarProviders(
            @NotNull ClassLoader loader) {
        List<DiscoveredRegistrarProvider> providers = new ArrayList<>();
        for (KekropEntityRegistrar registrar :
                ServiceLoader.load(KekropEntityRegistrar.class, loader)) {
            Class<?> providerClass = registrar.getClass();
            providers.add(
                    new DiscoveredRegistrarProvider(
                            providerClass.getName(), codeSourceOf(providerClass), registrar));
        }
        return providers;
    }

    /**
     * Best-effort code source for {@code providerClass} (diagnostic) — a {@code null} {@link
     * CodeSource} (no protection domain information, e.g. a bootstrap-loaded class) or a {@code
     * SecurityException} (a restrictive security manager rejecting the protection-domain query) never
     * breaks registration; either case degrades to a {@code null} result, reported as such in the
     * diagnostic messages below.
     */
    private static @Nullable String codeSourceOf(@NotNull Class<?> providerClass) {
        try {
            CodeSource codeSource = providerClass.getProtectionDomain().getCodeSource();
            if (codeSource == null) {
                return null;
            }
            URL location = codeSource.getLocation();
            return location == null ? null : location.toString();
        } catch (SecurityException e) {
            return null;
        }
    }

    /**
     * Logs the discovery/duplicate-name diagnostics and invokes every discovered provider, in discovery
     * order — the all-or-nothing loop {@link #invokeGeneratedRegistrarOnce(ClassLoader)} delegates to.
     * The provider count logged here is a per-provider count, not a per-module one: under {@code
     * kekrop-database-handler}'s per-entity registrar shape each provider IS one entity's
     * generated registrar, so this number is the count of entities the kekrop build processed across
     * every entity-declaring module on the classpath — never a per-module tally.
     */
    private static void invokeDiscoveredRegistrars(
            @NotNull List<@NotNull DiscoveredRegistrarProvider> providers) {
        if (providers.isEmpty()) {
            LOG.warn(zeroProvidersWarning());
            return;
        }

        LOG.info(discoveredProvidersMessage(providers.size(), classNamesOf(providers)));
        warnOnDuplicateProviderClassNames(providers);

        for (DiscoveredRegistrarProvider provider : providers) {
            invokeProvider(provider);
        }
    }

    private static @NotNull List<@NotNull String> classNamesOf(
            @NotNull List<@NotNull DiscoveredRegistrarProvider> providers) {
        List<String> classNames = new ArrayList<>();
        for (DiscoveredRegistrarProvider provider : providers) {
            classNames.add(provider.providerClassName());
        }
        return classNames;
    }

    /**
     * Invokes one provider's {@code registerAll} and logs how many entities it registered — measured as
     * the {@link EntityRegistry#all} size delta around the call (diagnostic: a measured
     * count, never a claimed one), never by intercepting the log to observe it. Under
     * {@code kekrop-database-handler}'s per-entity registrar shape, this count is normally
     * exactly {@code 1} per provider (one generated {@code <Entity>KekropRegistrar} per entity) — this
     * method measures whatever a provider actually registers either way, never assuming that shape.
     */
    private static void invokeProvider(@NotNull DiscoveredRegistrarProvider provider) {
        int before = EntityRegistry.all().size();
        provider.instance().registerAll();
        int registeredCount = EntityRegistry.all().size() - before;
        LOG.info(
                providerRegisteredMessage(
                        provider.providerClassName(), provider.codeSource(), registeredCount));
    }

    /**
     * The ERROR-level diagnostic for two providers reporting the same class name —
     * <b>structurally unreachable under the per-entity registrar naming {@code kekrop-database-handler}
     * generates: a generated {@code <Entity>KekropRegistrar}'s qualified name is derived
     * from the entity's OWN qualified name, and two entities cannot share a qualified name on one
     * classpath, so two registrars cannot collide either.</b> This guard is kept anyway, as a genuine
     * invariant check rather than an expected condition: it would only ever fire if that structural
     * guarantee were somehow broken (a future codegen change reintroducing a shared name, a hand-written
     * provider). Deliberately never throws: the registration that DID happen is still correct as far as
     * it goes, and failing hard here would be a NEW way to break an application that currently works.
     */
    private static void warnOnDuplicateProviderClassNames(
            @NotNull List<@NotNull DiscoveredRegistrarProvider> providers) {
        Map<String, String> codeSourceByClassName = new LinkedHashMap<>();
        for (DiscoveredRegistrarProvider provider : providers) {
            String className = provider.providerClassName();
            if (codeSourceByClassName.containsKey(className)) {
                LOG.error(
                        duplicateProviderClassNameWarning(
                                className,
                                codeSourceByClassName.get(className),
                                provider.codeSource()));
            } else {
                codeSourceByClassName.put(className, provider.codeSource());
            }
        }
    }

    /**
     * Builds the warning logged when zero {@link KekropEntityRegistrar} providers are discovered.
     * Package-private and returning the text rather than only logging it, so a test can assert the
     * exact content without intercepting the log (the same shape as {@code SchemaReconciler}'s {@code
     * orphanColumnsWarning}/{@code orphanTablesWarning}).
     */
    static @NotNull String zeroProvidersWarning() {
        return "No "
                + KekropEntityRegistrar.class.getSimpleName()
                + " provider was discovered via "
                + "ServiceLoader — either no module on this classpath declares @Table entities, or the "
                + "kekrop-maven-plugin did not run over the module(s) that do. A raw-lane-only "
                + "application is a legitimate configuration; if entities were expected, check that the "
                + "kekrop build actually processed them.";
    }

    /**
     * Same precedent as {@link #zeroProvidersWarning()}: the INFO discovery summary, directly assertable
     * — takes plain types only (never the private {@link DiscoveredRegistrarProvider}), so a test in
     * this package can call it without needing access to that internal type.
     */
    static @NotNull String discoveredProvidersMessage(
            int providerCount, @NotNull List<@NotNull String> providerClassNames) {
        return "Discovered "
                + providerCount
                + " "
                + KekropEntityRegistrar.class.getSimpleName()
                + " provider(s): "
                + providerClassNames
                + ".";
    }

    /**
     * Same precedent as {@link #zeroProvidersWarning()}: the per-provider INFO summary, directly
     * assertable — same plain-types-only rationale as {@link #discoveredProvidersMessage}.
     */
    static @NotNull String providerRegisteredMessage(
            @NotNull String providerClassName, @Nullable String codeSource, int registeredCount) {
        return "KekropEntityRegistrar provider '"
                + providerClassName
                + "' (code source: "
                + codeSource
                + ") registered "
                + registeredCount
                + (registeredCount == 1 ? " entity." : " entities.");
    }

    /** Same precedent as {@link #zeroProvidersWarning()}: the ERROR-level duplicate-class-name diagnostic,
     * directly assertable. */
    static @NotNull String duplicateProviderClassNameWarning(
            @NotNull String providerClassName,
            @Nullable String firstCodeSource,
            @Nullable String secondCodeSource) {
        return "Two KekropEntityRegistrar providers report the same class name '"
                + providerClassName
                + "' — code sources: '"
                + firstCodeSource
                + "' and '"
                + secondCodeSource
                + "'. Under "
                + "the per-entity registrar naming, a generated registrar's qualified name "
                + "is derived from its own entity's qualified name, so this should be structurally "
                + "impossible — one entity's registration may now be shadowed by another's.";
    }

    private static void requireNotAlreadyOpen(@NotNull String name) {
        if (REGISTRY.containsKey(name)) {
            throw alreadyOpenException(name);
        }
    }

    private static @NotNull KekropDatabaseException alreadyOpenException(@NotNull String name) {
        return new KekropDatabaseException(
                "A database is already open under name '"
                        + name
                        + "' — close it first, or "
                        + "choose a distinct KekropDatabaseConfig.name() for this one.");
    }

    /**
     * Runs {@link SchemaReconciler}, then {@link EnumColumnValidator},
     * on a connection borrowed directly from {@code dataSource}: after
     * dialect resolution, before the database becomes usable — a database is never registered, let
     * alone returned, while its schema might not match the model, or while a registered enum column
     * holds a value its enum does not declare. The connection is released back to {@code dataSource}
     * immediately afterward, regardless of outcome.
     *
     * <p>Borrowing the connection and releasing it afterward are diagnosed separately:
     * the {@code try}-with-resources block below covers only the implicit {@code
     * connection.close}, so a close failure is never misreported under the "failed to obtain a
     * connection" message — reconciliation/validation themselves already succeeded by the time {@code
     * close} runs.
     *
     * <p>Package-private rather than {@code private}: also a test seam (precedent: {@link
     * #openInternal}), letting the version-guard test suite exercise the guard and its ordering ahead
     * of reconciliation directly, with an injected {@link Dialect}/{@link Connection} pair, without
     * going through {@code DialectResolver}'s real {@link java.util.ServiceLoader} discovery.
     *
     * @throws KekropDatabaseException wrapping any {@link SQLException} from borrowing the connection
     *                                 itself, from releasing it afterward, or propagated from {@link
     *                                 SchemaReconciler} (introspection failure, a corrupted id column, or
     *                                 a failed DDL statement) or {@link EnumColumnValidator} (an unknown
     *                                 stored enum value, or a validation query failure); or thrown by
     *                                 {@link #verifyServerMajorVersion} on a server major-version
     *                                 mismatch, which this method runs first, on the same
     *                                 connection, before {@link SchemaReconciler} ever sees it
     */
    static void reconcileSchema(
            @NotNull Dialect dialect,
            @NotNull DataSource dataSource,
            @NotNull KekropDatabaseConfig config) {
        Connection connection = obtainConnectionForReconciliation(dataSource);
        try (connection) {
            verifyServerMajorVersion(dialect, connection);
            requireDeclaredCollationsExist(dialect, connection, config);
            Set<String> alwaysKnownPhysicalNames = applyChangeLog(dialect, connection, config);
            SchemaReconciler.reconcile(dialect, connection, config, alwaysKnownPhysicalNames);
            EnumColumnValidator.validate(connection, config);
        } catch (SQLException e) {
            throw new KekropDatabaseException(
                    "Failed to release the connection after schema reconciliation at open().", e);
        }
    }

    /**
     * Fails the open when a {@code MANAGED} table of the model declares a collation the connected database
     * does not have ({@code DATABASE-CORE-COLLATION-3}). Runs before the change log and the reconciliation
     * plan, so a failed open has executed no DDL of this open; the database is not registered then.
     *
     * @param dialect    the database dialect, asked whether each declared collation exists
     * @param connection the reconciliation connection the catalog query runs on
     * @param config     the open configuration, whose table-name prefix the refusal message applies
     * @throws KekropDatabaseException naming the table, the column and the collation, or wrapping a
     *                                 failure of the catalog query
     */
    private static void requireDeclaredCollationsExist(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config) {
        // One catalog query per distinct name, however many columns declare it.
        Map<String, Boolean> known = new LinkedHashMap<>();
        for (TableMeta table : EntityRegistry.all()) {
            if (table.schemaMode() != SchemaMode.MANAGED) {
                continue;
            }
            for (AttributeMeta attribute : table.attributes()) {
                String collation = attribute.collation();
                if (collation == null) {
                    continue;
                }
                Boolean cached = known.get(collation);
                if (cached == null) {
                    try {
                        cached = dialect.collationExists(connection, collation);
                    } catch (SQLException e) {
                        throw new KekropDatabaseException(
                                "Failed to check whether the collation '"
                                        + collation
                                        + "' exists at open().",
                                e);
                    }
                    known.put(collation, cached);
                }
                boolean exists = cached;
                if (!exists) {
                    throw new KekropDatabaseException(
                            "Table '"
                                    + config.tableNamePrefix()
                                    + table.name()
                                    + "', column '"
                                    + attribute.name()
                                    + "' declares the collation '"
                                    + collation
                                    + "', which the database does not have"
                                    + " (DATABASE-CORE-COLLATION-3) — nothing was changed.");
                }
            }
        }
    }

    /**
     * The change-log integration point: discovers the {@link
     * ChangeLog} registered for {@code config.name} (via {@link
     * ChangeLogRegistry#discoverAndResolve}) and, when one exists, applies it with {@link
     * ChangeLogRunner#apply} on the SAME connection, strictly before {@link
     * SchemaReconciler#reconcile(Dialect, Connection, KekropDatabaseConfig, Set)}
     * runs. A database with no registered {@link ChangeLog} skips this step entirely.
     *
     * @return the change-log history table's own physical name, as the sole element of a one-element set
     *         {@link SchemaReconciler#reconcile(Dialect, Connection, KekropDatabaseConfig, Set)} must
     *         never mistake for an orphan — when a {@link ChangeLog} was actually applied; an empty set
     *         otherwise (nothing was created, so nothing needs protecting)
     */
    private static @NotNull Set<@NotNull String> applyChangeLog(
            @NotNull Dialect dialect,
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config) {
        ChangeLog changeLog = ChangeLogRegistry.discoverAndResolve(config.name());
        if (changeLog == null) {
            return Set.of();
        }
        ChangeLogRunner.apply(dialect, connection, config, changeLog);
        return Set.of(config.tableNamePrefix() + ChangeLogRunner.HISTORY_TABLE_LOGICAL_NAME);
    }

    /**
     * The server major-version guard itself: fails fast when the
     * connected server's major version differs from what {@code dialect} declares it was built and
     * tested against. Runs unconditionally for every {@code dialect} — {@link
     * Dialect#supportedServerMajorVersion} is abstract with no opt-out ({@code DATABASE-CORE-OPEN-4}).
     *
     * <p>A failure to read the server's own metadata is diagnosed separately from a genuine mismatch,
     * and separately again from {@link #reconcileSchema}'s own connection-release {@link SQLException}
     * handling (precedent: {@link #reconcileSchema}'s own Javadoc on diagnosing borrow vs. release
     * failures separately) — this method never lets a checked {@link SQLException} escape, so it can
     * never be misreported under {@code reconcileSchema}'s "failed to release the connection" message.
     *
     * @throws KekropDatabaseException naming both the expected and the found major version on a
     *                                 mismatch, or wrapping a {@link SQLException} raised while reading
     *                                 the connected server's own metadata
     */
    private static void verifyServerMajorVersion(
            @NotNull Dialect dialect, @NotNull Connection connection) {
        int expected = dialect.supportedServerMajorVersion();
        int found;
        try {
            found = connection.getMetaData().getDatabaseMajorVersion();
        } catch (SQLException e) {
            throw new KekropDatabaseException(
                    "Failed to read the connected server's major version while verifying dialect '"
                            + dialect.name()
                            + "' compatibility at open().",
                    e);
        }
        if (found != expected) {
            throw new KekropDatabaseException(
                    "Server major-version mismatch for dialect '"
                            + dialect.name()
                            + "': built and "
                            + "tested against major "
                            + expected
                            + ", but the connected server reports "
                            + "major "
                            + found
                            + " — refusing to open before any schema reconciliation "
                            + "is attempted against a server this dialect was never verified against.");
        }
    }

    private static @NotNull Connection obtainConnectionForReconciliation(
            @NotNull DataSource dataSource) {
        try {
            return dataSource.getConnection();
        } catch (SQLException e) {
            throw new KekropDatabaseException(
                    "Failed to obtain a connection for schema reconciliation at open().", e);
        }
    }

    /**
     * The database registered under {@code name}.
     *
     * @param name the registry name a database was {@link #open(KekropDatabaseConfig) opened} under
     * @return the database registered under {@code name}
     * @throws KekropDatabaseException if no database is open under {@code name}
     * @throws NullPointerException    if {@code name} is {@code null}
     */
    public static @NotNull KekropDatabase get(@NotNull String name) {
        Objects.requireNonNull(name, "name");
        KekropDatabase database = REGISTRY.get(name);
        if (database == null) {
            throw new KekropDatabaseException(
                    "No database is open under name '"
                            + name
                            + "' — call KekropDatabase.open(...) first.");
        }
        return database;
    }

    /**
     * The default open database: the one registered under {@link KekropDatabaseConfig#DEFAULT_NAME}, or
     * — if none carries that name — the sole open database, when exactly one is open.
     *
     * @return the default (or sole) open database
     * @throws KekropDatabaseException if no database is open, or if several are open and none carries
     *                                 the default name (ambiguous — use {@link #get(String)} instead),
     *                                 never an NPE
     */
    public static @NotNull KekropDatabase get() {
        KekropDatabase byDefaultName = REGISTRY.get(KekropDatabaseConfig.DEFAULT_NAME);
        if (byDefaultName != null) {
            return byDefaultName;
        }
        if (REGISTRY.size() == 1) {
            return REGISTRY.values().iterator().next();
        }
        if (REGISTRY.isEmpty()) {
            throw new KekropDatabaseException(
                    "No database is open — call KekropDatabase.open(...) first.");
        }
        throw new KekropDatabaseException(
                "Several databases are open ("
                        + REGISTRY.keySet()
                        + ") and none is registered under the "
                        + "default name '"
                        + KekropDatabaseConfig.DEFAULT_NAME
                        + "' — call "
                        + "KekropDatabase.get(name) to select one explicitly.");
    }

    /**
     * Deregisters this database and, if it owns its {@link DataSource} (built by {@link
     * #open(KekropDatabaseConfig)}), closes every connection in it. Idempotent: closing an
     * already-closed database is a no-op. Never closes an injected {@link DataSource} (see the class
     * Javadoc) — ownership is decided by which {@code open(...)} overload created this instance ({@link
     * #ownedPool}), never by {@code instanceof}: {@link ConnectionPool} is a public class an application
     * may itself construct and inject via {@link #open(DataSource, KekropDatabaseConfig)}, including one
     * shared across more than one {@code KekropDatabase}.
     */
    @Override
    public void close() {
        REGISTRY.remove(config.name(), this);
        if (ownedPool != null) {
            ownedPool.closeAll();
        }
    }

    /**
     * Runs {@code work} inside one transaction bound to the calling thread: normal return
     * commits, any {@link Throwable} rolls back and rethrows unchanged. See {@link
     * TransactionContext} for the full contract (nesting, thread-binding, connection hygiene).
     *
     * <p>This transaction is ordinary: it cannot be joined, so a transaction call nested in {@code work}
     * on this thread is refused. Use {@link #joinableTransaction(Supplier)} as the outer call when
     * code reached from {@code work} may open a transaction of its own.
     *
     * @param <T>  the type {@code work} produces
     * @param work the callback to run inside the bound transaction
     * @return {@code work}'s own result
     * @throws NullPointerException    if {@code work} is {@code null}
     * @throws KekropDatabaseException if an ordinary (non-joinable) transaction is already bound to this
     *                                 thread (a nested call joins only a joinable transaction, {@code
     *                                 DATABASE-CORE-TRANSACTION-6}, {@code DATABASE-CORE-TRANSACTION-13}),
     *                                 a connection cannot be obtained or switched to manual-commit mode,
     *                                 or the final commit fails
     */
    public <T> @Nullable T transaction(@NotNull Supplier<T> work) {
        return transactionContext.transaction(work);
    }

    /**
     * {@link #transaction(Supplier)} for work with no result.
     *
     * @param work the callback to run inside the bound transaction
     * @throws NullPointerException    if {@code work} is {@code null}
     * @throws KekropDatabaseException as for {@link #transaction(Supplier)}
     */
    public void transaction(@NotNull Runnable work) {
        Objects.requireNonNull(work, "work");
        transactionContext.transaction(() -> {
            work.run();
            return null;
        });
    }

    /**
     * Like {@link #transaction(Supplier)}, but the opened transaction can be joined: a {@code
     * transaction(...)} or {@code joinableTransaction(...)} call of this database nested inside {@code
     * work} on the same thread joins it flat (no savepoints). The outer transaction alone commits or
     * rolls back, and a {@link Throwable} escaping a joined call dooms it even if the caller swallows it
     * ({@code DATABASE-CORE-TRANSACTION-12} to {@code DATABASE-CORE-TRANSACTION-14}). Another {@code
     * KekropDatabase} is never joined ({@code DATABASE-CORE-TRANSACTION-15}).
     *
     * <p>Why it exists: a service can always open "its" transaction with this call, whether or not its
     * caller already holds a joinable one.
     *
     * @param <T>  the type {@code work} produces
     * @param work the callback to run inside the joinable transaction
     * @return {@code work}'s own result
     * @throws NullPointerException    if {@code work} is {@code null}
     * @throws KekropDatabaseException if an ordinary (non-joinable) transaction is already bound to this
     *                                 thread ({@code DATABASE-CORE-TRANSACTION-6}; inside a joinable one
     *                                 the call joins it instead); for a connection or commit failure, as
     *                                 for {@link #transaction(Supplier)}; or if {@code work} returned
     *                                 normally after a joined transaction failed inside it (the outer
     *                                 one is rolled back). A throwable {@code work} itself throws is
     *                                 rethrown unchanged.
     */
    public <T> @Nullable T joinableTransaction(@NotNull Supplier<T> work) {
        return transactionContext.joinableTransaction(work);
    }

    /**
     * {@link #joinableTransaction(Supplier)} for work with no result.
     *
     * @param work the callback to run inside the joinable transaction
     * @throws NullPointerException    if {@code work} is {@code null}
     * @throws KekropDatabaseException as for {@link #joinableTransaction(Supplier)}
     */
    public void joinableTransaction(@NotNull Runnable work) {
        Objects.requireNonNull(work, "work");
        transactionContext.joinableTransaction(() -> {
            work.run();
            return null;
        });
    }

    /**
     * Whether a transaction of this database, ordinary or joinable, is bound to the calling thread. Only
     * reads: it never opens, joins or alters a transaction. A transaction of another {@code
     * KekropDatabase} does not count ({@code DATABASE-CORE-TRANSACTION-15}), nor does one bound to
     * another thread ({@code DATABASE-CORE-TRANSACTION-10}).
     *
     * <p>Why it exists: it lets a caller decide between riding the transaction it is already in and
     * opening its own, or refuse to run inside one, without provoking the nested-call refusal.
     *
     * @return {@code true} if the calling thread is inside a {@link #transaction} or {@link
     *         #joinableTransaction} of this database
     */
    public boolean isTransactionBound() {
        return transactionContext.isTransactionBound();
    }

    /**
     * The single internal execution point every generated persistence method and the raw lane
     * route through — see {@link TransactionContext#withConnection}.
     *
     * @param <T>    the type {@code action} produces
     * @param action the callback to run against a connection (fresh and auto-committed, or the bound
     *               transaction's, per {@link TransactionContext})
     * @return {@code action}'s own result
     * @throws NullPointerException    if {@code action} is {@code null}
     * @throws KekropDatabaseException wrapping any {@link SQLException} thrown by {@code action} or by
     *                                 obtaining the connection
     */
    public <T> @Nullable T withConnection(@NotNull ConnectionCallback<T> action) {
        return transactionContext.withConnection(action);
    }

    /**
     * The static-shaped lookup surface for {@code entityClass} ({@code DATABASE-CORE-DATABASE-1}):
     * {@link KekropTableController#get}/{@link
     * KekropTableController#count} are exactly this executor's select-by-id/count.
     *
     * @param <T>         the entity type {@code entityClass} names
     * @param entityClass the entity class to obtain the controller for
     * @return the static-shaped lookup surface for {@code entityClass}
     * @throws NullPointerException if {@code entityClass} is {@code null}
     */
    public <T extends KekropEntity> @NotNull KekropTableController<T> table(
            @NotNull Class<T> entityClass) {
        Objects.requireNonNull(entityClass, "entityClass");
        return new TableController<>(entityClass, crudExecutor);
    }

    /**
     * The handler-generated {@code save} override's runtime call target:
     * a one-line delegation into this database's own {@link #crudExecutor} — see {@link
     * CrudExecutor#save} for the full insert-vs-update contract. Deliberately erased ({@code
     * KekropEntity}, not a type parameter): there is no return type to refine, and the erased shape
     * avoids any bridge-method concerns at the generated call site.
     *
     * @param entity the entity to persist, never {@code null}
     * @throws NullPointerException    if {@code entity} is {@code null}
     * @throws KekropDatabaseException for the failures {@link CrudExecutor#save} documents (including
     *                                 its {@code KekropConstraintViolationException} and {@code
     *                                 KekropOptimisticLockException} subtypes)
     */
    public void save(@NotNull KekropEntity entity) {
        crudExecutor.save(entity);
    }

    /**
     * The handler-generated {@code delete} override's runtime call target:
     * a one-line delegation into this database's own {@link #crudExecutor} — see {@link
     * CrudExecutor#delete} for the full contract.
     *
     * @param entity the entity to delete, never {@code null}
     * @throws NullPointerException    if {@code entity} is {@code null}
     * @throws KekropDatabaseException for the failures {@link CrudExecutor#delete} documents (including
     *                                 {@code KekropRowNotFoundException} when no row has this id)
     */
    public void delete(@NotNull KekropEntity entity) {
        crudExecutor.delete(entity);
    }

    /**
     * The handler-generated {@code deleteIfExists} override's runtime call target: a one-line
     * delegation into this database's own {@link #crudExecutor} — see {@link CrudExecutor#deleteIfExists}
     * for the full contract.
     *
     * <p>Reports the same three outcomes as the {@link KekropEntity#deleteIfExists} contract member
     * this delegates for: returns {@code true} when the row existed and was deleted, {@code false}
     * when no row with this id existed (someone else already deleted it, or it was never there), and
     * throws when {@code entity.id} is {@code null} (never persisted).
     *
     * @param entity the entity to delete, never {@code null}
     * @return {@code true} if a persisted row existed and was deleted, {@code false} if no row with
     *     this id existed
     * @throws NullPointerException    if {@code entity} is {@code null}
     * @throws KekropDatabaseException for the failures {@link CrudExecutor#deleteIfExists} documents
     */
    public boolean deleteIfExists(@NotNull KekropEntity entity) {
        return crudExecutor.deleteIfExists(entity);
    }

    /**
     * The public raw lane: runs {@code sql} as a query, bind parameters only,
     * and returns every result row fully materialized into a {@link KekropRow} — no streaming (the
     * {@link java.sql.ResultSet} is entirely consumed inside {@link #withConnection}'s scope before the
     * connection is released). A {@code null} element of {@code params} binds an untyped SQL {@code
     * NULL}; every other element is bound via {@code PreparedStatement.setObject} as-is.
     *
     * @param sql    the query text, with {@code ?} bind-parameter placeholders
     * @param params the bind values, positional, matching {@code sql}'s placeholders
     * @return every result row, fully materialized
     * @throws org.kekrop.database.KekropDatabaseException wrapping any underlying JDBC failure; the
     *                                                      message carries the SQL text, never the bind
     *                                                      values
     * @throws NullPointerException if {@code sql} or the {@code params} array itself is {@code null}
     */
    public @NotNull List<@NotNull KekropRow> query(
            @NotNull String sql, @Nullable Object @NotNull ... params) {
        return rawExecutor.query(sql, params);
    }

    /**
     * The public raw lane's entity-typed query: runs {@code sql} as a query
     * and materializes every result row into an {@code entityClass} instance, reusing the same {@link
     * org.kekrop.database.core.metadata.EntityAccess#fromRow} read half {@link #table} uses. The result
     * set MUST carry every entity column, including {@code id} (typical shape: {@code SELECT *} or a
     * full column list) — a partial selection is {@link #query}'s job, not this method's.
     *
     * @param <T>         the entity type {@code entityClass} names
     * @param entityClass the entity class each result row is materialized into
     * @param sql         the query text, with {@code ?} bind-parameter placeholders
     * @param params      the bind values, positional, matching {@code sql}'s placeholders
     * @return every result row, materialized into an {@code entityClass} instance
     * @throws org.kekrop.database.KekropDatabaseException wrapping any underlying JDBC failure (message
     *                                                      carries the SQL text, never the bind values),
     *                                                      or — addressed by {@code entityClass}, with a
     *                                                      "queryAs requires the full entity row" hint —
     *                                                      if the result set is missing a required
     *                                                      column
     * @throws NullPointerException if {@code entityClass}, {@code sql} or the {@code params} array
     *                              itself is {@code null}
     */
    public <T extends KekropEntity> @NotNull List<@NotNull T> queryAs(
            @NotNull Class<T> entityClass,
            @NotNull String sql,
            @Nullable Object @NotNull ... params) {
        return rawExecutor.queryAs(entityClass, sql, params);
    }

    /**
     * The public raw lane's update/DDL entry point: runs {@code sql}, bind
     * parameters only, and returns the number of affected rows. Unlike {@link #table}'s generated
     * update/delete paths, {@code 0} affected rows is a normal outcome here — the raw lane never
     * second-guesses user-written SQL.
     *
     * @param sql    the update/DDL text, with {@code ?} bind-parameter placeholders
     * @param params the bind values, positional, matching {@code sql}'s placeholders
     * @return the number of affected rows
     * @throws org.kekrop.database.KekropDatabaseException wrapping any underlying JDBC failure; the
     *                                                      message carries the SQL text, never the bind
     *                                                      values
     * @throws NullPointerException if {@code sql} or the {@code params} array itself is {@code null}
     */
    public int execute(@NotNull String sql, @Nullable Object @NotNull ... params) {
        return rawExecutor.execute(sql, params);
    }

    /**
     * The {@link Dialect} resolved at {@code open(...)}, backing the CRUD/DDL/reconciliation machinery.
     * Exposed for framework-internal collaborators; application code does not need it.
     *
     * @return the resolved dialect
     */
    public @NotNull Dialect dialect() {
        return dialect;
    }

    /**
     * The configuration this database was opened with.
     *
     * @return this database's configuration
     */
    public @NotNull KekropDatabaseConfig config() {
        return config;
    }

    /**
     * Test-visible reset hook: clears every registered database without closing it. Package-private,
     * since {@link #REGISTRY} is static, process-wide state (precedent: {@code EntityRegistry.reset()}).
     */
    static void resetRegistry() {
        REGISTRY.clear();
    }

    /**
     * Test-visible reset hook for the registrar once-per-JVM latch:
     * clears {@link #registrarInvoked} so a test observing the "absent registrar" branch of {@link
     * #invokeGeneratedRegistrarOnce} is not silently short-circuited by an earlier test in the same
     * module/JVM (surefire runs a module's test classes in one JVM by default) having already consumed the
     * latch. Package-private, same precedent as {@link #resetRegistry}; {@code synchronized} to match
     * {@link #invokeGeneratedRegistrarOnce}'s own guard. Also clears {@link #registrarFailure}
     * — otherwise a test that exercised the sticky-failure branch would leak a
     * non-null cause into every later test's first attempt in the same JVM.
     */
    static synchronized void resetRegistrarLatch() {
        registrarInvoked = false;
        registrarFailure = null;
    }
}

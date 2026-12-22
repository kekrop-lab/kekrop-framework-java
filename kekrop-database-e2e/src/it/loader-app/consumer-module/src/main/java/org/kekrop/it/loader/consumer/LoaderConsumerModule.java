package org.kekrop.it.loader.consumer;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.KekropDatabaseModule;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * A consumer-shaped {@link KekropModule}: lives in its OWN reactor module and
 * Maven artifact — {@code consumer-module}, a sibling of {@code kekrop-database-e2e}'s own {@code
 * loader-app} sandbox, never a class inside any {@code kekrop-*} framework artifact — declaring {@link
 * #after} against the framework's own {@link KekropDatabaseModule}.
 * This is the "auth module that must come up after the database" the Issue itself describes:
 * discovered purely via {@code ServiceLoader} (this class's own {@code
 * META-INF/services/org.kekrop.lifecycle.KekropModule} entry, shipped in {@code
 * src/main/resources} exactly like any real consumer artifact would ship it), with zero code in
 * {@code kekrop-lifecycle} or {@code kekrop-database-core} aware this class exists (scope
 * point 2 — "extensibility is the point", proven rather than assumed by this module simply living
 * outside every framework artifact).
 *
 * <p><b>Static, resettable hooks — not production shape, an e2e test seam.</b> {@link
 * org.kekrop.lifecycle.KekropLifecycle#start} constructs modules via {@code ServiceLoader}, so the
 * app-level {@code *IT} suite (a different reactor module, {@code app}) has no constructor it could
 * pass per-test behavior through. These static members are the only channel available for driving
 * "the next {@link #init} observes an already-open database" and "the next
 * {@link #init} fails, naming the original exception" from the test. {@link
 * #reset} MUST be called between test methods sharing one JVM ({@code forkCount=1}/{@code
 * reuseForks=true}, same convention as every other sandbox in this rig) so state never leaks across
 * tests.
 *
 * <p><b>addition: a gated {@link #init}/{@link #shutdown}, and a
 * {@link #ready} that reflects this module's own lifecycle state.</b> This module already orders
 * after {@link KekropDatabaseModule} (the "a test module ordered after the database" own DoD
 * names for its "during startup" scenario) and already shuts down before it in the reverse order — it
 * only needed a deterministic way to hold {@link #init}/{@link #shutdown} open long enough for the
 * app-level {@code *IT} suite to poll {@code kekrop-monitor}'s HTTP endpoints mid-startup/mid-shutdown,
 * mirroring {@code kekrop-monitor}'s own {@code GateModule} test double (oracle). {@link
 * #ready} — left at the interface default {@code true} before this Task, since nothing here needed a
 * readiness story of its own — now reports {@code false} before {@link #init} has actually FINISHED
 * (the interface default answered {@code true} for the entire construction-to-end-of-init
 * window too, contrary to {@link org.kekrop.lifecycle.KekropModule#ready}'s own documented "before this
 * module is actually serving" half — exactly what made scenario 1 read everyone UP while this module's own
 * gated {@code init} was still blocked) and again from the moment {@link #shutdown} begins — exactly the
 * contract every well-behaved participant is expected to honor (and exactly what
 * {@link KekropDatabaseModule#ready}, already does): without this, the aggregate
 * {@code /health/ready} view would read UP either during startup or throughout this module's own teardown,
 * and own scenarios would have nothing of their own to observe.
 */
public final class LoaderConsumerModule implements KekropModule {

    /**
     * This module's own identity — collision-free against the framework's own {@link
     * KekropDatabaseModule#ID}, and named in every startup/shutdown/rollback log line the loader
     * prints.
     */
    public static final @NotNull String ID = "it-loader-consumer";

    private static final @NotNull AtomicReference<RuntimeException> PENDING_FAILURE = new AtomicReference<>();
    private static final @NotNull AtomicReference<RuntimeException> LAST_THROWN_FAILURE = new AtomicReference<>();
    private static final @NotNull AtomicInteger INIT_COUNT = new AtomicInteger();
    private static final @NotNull AtomicInteger SHUTDOWN_COUNT = new AtomicInteger();
    private static final @NotNull AtomicBoolean DATABASE_OPEN_DURING_LAST_INIT = new AtomicBoolean();

    /**
     * Set the instant {@link #shutdown} begins — read by {@link #ready}, so a caller polling
     * concurrently during shutdown observes {@code false} (mirrors
     * {@link KekropDatabaseModule}'s identical field). {@code volatile}: {@link #ready} is called from
     * a different thread than the one calling {@link #shutdown}.
     */
    private static volatile boolean shuttingDown = false;

    /**
     * Set {@code true} only at the very end of a successful {@link #init} — read by {@link #ready()}
     * alongside {@link #shuttingDown} ({@link KekropModule#ready()}'s
     * contract demands {@code false} both BEFORE this module is actually serving and again once {@link #shutdown}
     * begins; this field is the "before" half, {@link #shuttingDown} the "again" half). Left {@code false}
     * on a failing {@link #init} (the {@code throw} below returns before this is ever set) — a module that
     * never finished initializing was never serving either. {@code volatile}: read by {@link #ready()}
     * from a different thread than the one calling {@link #init}.
     */
    private static volatile boolean initialized = false;

    /**
     * gate pair for {@link #init}: {@code null} (the default) means {@link #init} never
     * blocks at all — unarmed, exactly the earlier behavior every other {@code *IT} in this rig still
     * relies on. {@link #armInitGate} arms both latches together; {@link #reset} clears them back to
     * {@code null}.
     */
    private static volatile @Nullable CountDownLatch initEntered;
    private static volatile @Nullable CountDownLatch initRelease;

    /** gate pair for {@link #shutdown} — same shape and same unarmed-by-default rule. */
    private static volatile @Nullable CountDownLatch shutdownEntered;
    private static volatile @Nullable CountDownLatch shutdownRelease;

    /**
     * Resets every static observation/control hook. Call this in an {@code @AfterEach} (or at the start
     * of every test) so one test method's behavior never bleeds into the next in a shared-fork JVM.
     */
    public static void reset() {
        PENDING_FAILURE.set(null);
        LAST_THROWN_FAILURE.set(null);
        INIT_COUNT.set(0);
        SHUTDOWN_COUNT.set(0);
        DATABASE_OPEN_DURING_LAST_INIT.set(false);
        shuttingDown = false;
        initialized = false;
        initEntered = null;
        initRelease = null;
        shutdownEntered = null;
        shutdownRelease = null;
    }

    /**
     * Arms {@link #init} to block once entered: the NEXT {@link #init} call counts down the
     * latch {@link #awaitInitEntered(Duration)} waits on, then blocks until {@link #releaseInitGate} is
     * called — mirroring {@code kekrop-monitor}'s own {@code GateModule} test double (oracle), so a caller can deterministically observe {@code kekrop-monitor}'s health endpoints while
     * this module (ordered after {@link KekropDatabaseModule}) is still mid-{@code init}.
     */
    public static void armInitGate() {
        initEntered = new CountDownLatch(1);
        initRelease = new CountDownLatch(1);
    }

    /**
     * Waits up to {@code timeout} for an armed {@link #init} call to actually enter (i.e. for the
     * gate-holding {@link #init} invocation this module's own {@code ServiceLoader}-discovered instance
     * is currently running).
     *
     * @return {@code true} if {@link #init} entered before {@code timeout} elapsed; {@code false} if the
     * gate was never armed, or entry was not observed in time
     */
    public static boolean awaitInitEntered(@NotNull Duration timeout) throws InterruptedException {
        CountDownLatch entered = initEntered;
        return entered != null && entered.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Releases an {@link #init} call currently blocked on an armed gate; a no-op if none is armed. */
    public static void releaseInitGate() {
        CountDownLatch release = initRelease;
        if (release != null) {
            release.countDown();
        }
    }

    /** {@link #armInitGate()}'s sibling for {@link #shutdown} — same shape, same rules. */
    public static void armShutdownGate() {
        shutdownEntered = new CountDownLatch(1);
        shutdownRelease = new CountDownLatch(1);
    }

    /** {@link #awaitInitEntered(Duration)}'s sibling for {@link #shutdown}. */
    public static boolean awaitShutdownEntered(@NotNull Duration timeout) throws InterruptedException {
        CountDownLatch entered = shutdownEntered;
        return entered != null && entered.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** {@link #releaseInitGate()}'s sibling for {@link #shutdown}. */
    public static void releaseShutdownGate() {
        CountDownLatch release = shutdownRelease;
        if (release != null) {
            release.countDown();
        }
    }

    /**
     * Arms the NEXT {@link #init} call to throw {@code failure} (— simulating
     * the exact hazard the filing consumer hit: a second module's {@code init} failing after the
     * database already came up). The exact same instance is recorded via {@link #lastThrownFailure}
     * before being thrown, so a caller can assert on IDENTITY, not merely on message/type equality —
     * proving "the ORIGINAL exception is what reaches the caller" rather than a reconstructed one.
     */
    public static void failNextInitWith(@NotNull RuntimeException failure) {
        PENDING_FAILURE.set(Objects.requireNonNull(failure, "failure"));
    }

    public static int initCount() {
        return INIT_COUNT.get();
    }

    public static int shutdownCount() {
        return SHUTDOWN_COUNT.get();
    }

    /**
     * Whether the most recent {@link #init} call observed an already-open database via {@link
     * KekropDatabase#get} — never merely assumed from ordering, but measured
     * inside {@code init} itself by attempting the real static lookup.
     */
    public static boolean databaseWasOpenDuringLastInit() {
        return DATABASE_OPEN_DURING_LAST_INIT.get();
    }

    /**
     * The exact exception instance the most recent {@link #init} call threw, or {@code null} if none
     * has thrown yet since the last {@link #reset()} — the identity anchor {@link #failNextInitWith}'s
     * own javadoc describes.
     */
    public static RuntimeException lastThrownFailure() {
        return LAST_THROWN_FAILURE.get();
    }

    @Override
    public @NotNull String id() {
        return ID;
    }

    @Override
    public @NotNull Set<Class<? extends KekropModule>> after() {
        // Named by CLASS, never by string — this consumer-shaped module actually
        // depends on kekrop-database-core (compile dependency, pom.xml) to reference this class.
        return Set.of(KekropDatabaseModule.class);
    }

    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        INIT_COUNT.incrementAndGet();
        DATABASE_OPEN_DURING_LAST_INIT.set(isDatabaseOpen());
        awaitGateIfArmed(initEntered, initRelease);

        RuntimeException failure = PENDING_FAILURE.getAndSet(null);
        if (failure != null) {
            LAST_THROWN_FAILURE.set(failure);
            throw failure;
        }
        // Success path only: a module that never finished initializing was never serving, so a failing
        // init above must never reach this line.
        initialized = true;
    }

    @Override
    public void shutdown() {
        // False from the instant shutdown begins, strictly before the (possibly gated,
        // possibly slow) work below — see ready()'s own javadoc for why this ordering matters.
        shuttingDown = true;
        SHUTDOWN_COUNT.incrementAndGet();
        awaitGateIfArmed(shutdownEntered, shutdownRelease);
    }

    /**
     * Reports readiness ({@link KekropModule#ready} contract):
     * {@code false} before {@link #init} has actually completed, and again from the
     * moment {@link #shutdown} begins; {@code true} only in between. This module has no external
     * resource of its own to derive readiness from (unlike {@link KekropDatabaseModule}), so both edges
     * are tracked explicitly via {@link #initialized}/{@link #shuttingDown} rather than falling out of
     * some other field's own null-until-opened shape.
     */
    @Override
    public boolean ready() {
        return initialized && !shuttingDown;
    }

    /**
     * Shared gate mechanic behind {@link #init}/{@link #shutdown}: counts down {@code
     * entered} (if armed) so a waiting {@link #awaitInitEntered(Duration)}/{@link
     * #awaitShutdownEntered(Duration)} caller observes entry, then blocks on {@code release} (if armed)
     * until {@link #releaseInitGate}/{@link #releaseShutdownGate} is called. A no-op when neither
     * latch is armed ({@code null} default every earlier  {@code *IT} in this rig still relies on).
     */
    private static void awaitGateIfArmed(@Nullable CountDownLatch entered, @Nullable CountDownLatch release) {
        if (entered == null) {
            return;
        }
        entered.countDown();
        if (release == null) {
            return;
        }
        try {
            release.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Measures — never assumes — whether the framework's database is already open, by attempting the
     * real {@link KekropDatabase#get()} static lookup and treating its documented
     * {@link KekropDatabaseException} ("no database is open") as the negative answer.
     */
    private static boolean isDatabaseOpen() {
        try {
            KekropDatabase.get();
            return true;
        } catch (KekropDatabaseException notOpenYet) {
            return false;
        }
    }
}

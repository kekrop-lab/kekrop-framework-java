package org.kekrop.database.it;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.EnvironmentDatabaseProvider;
import org.kekrop.database.testkit.TestDatabaseProvider;
import org.kekrop.database.testkit.TestDatabaseProviderSelector;
import org.kekrop.database.testkit.TestcontainersDatabaseProvider;

/**
 * This rig's own three environment variables, bound to the published testkit's settings resolution,
 * plus the self-starting container fallback.
 *
 * <p><b>What this class is, and what it deliberately is not.</b> It is the rig's <i>binding table</i> —
 * the three variable names, which are this repository's internal naming and which
 * {@code kekrop-database-testkit} deliberately refuses to hardcode (a consumer using {@code DND_IT_*}
 * would otherwise have to adopt someone else's prefix). It is <b>not</b> a second implementation of
 * settings resolution: reading the variables, the fallback to a self-started container and the
 * availability check all happen inside {@link EnvironmentDatabaseProvider},
 * {@link TestcontainersDatabaseProvider} and {@link TestDatabaseProviderSelector}. The rig owns the
 * names; the testkit owns the mechanics ({@code DATABASE-IT-SETTINGS-8}). The class is {@code final},
 * with a private constructor and static methods only.
 *
 * <p>Variables and defaults: {@code DATABASE-IT-SETTINGS-1}, {@code DATABASE-IT-SETTINGS-3}.
 *
 * <p>Candidate order: {@code DATABASE-IT-SETTINGS-2}.
 *
 * <p>Provider lifecycle: {@code DATABASE-IT-SETTINGS-5}, {@code DATABASE-IT-SETTINGS-9}.
 */
public final class ItDatabaseSettings {

    /** The environment variable carrying this rig's JDBC URL. */
    public static final @NotNull String ENV_JDBC_URL = "KEKROP_IT_JDBC_URL";

    /** The environment variable carrying this rig's database user. */
    public static final @NotNull String ENV_USER = "KEKROP_IT_DB_USER";

    /** The environment variable carrying this rig's database password. */
    public static final @NotNull String ENV_PASSWORD = "KEKROP_IT_DB_PASSWORD";

    private ItDatabaseSettings() {}

    /**
     * The provider {@link #resolve()} acquired, kept only so the shutdown hook can release it. Written
     * and read solely from {@code synchronized} static methods on this class, so every access is
     * serialized on this class's own monitor; this module's own {@code maven-failsafe-plugin}
     * configuration also forbids parallel execution (see the class Javadoc), so contention here is
     * theoretical, not something this module could ever actually exercise — the lock is defensive, not
     * load-bearing on top of that configuration.
     */
    private static @Nullable TestDatabaseProvider acquiredProvider;

    /** The settings {@link #acquiredProvider} produced; {@code null} until the first {@link #resolve()}. */
    private static @Nullable ConnectionSettings cachedSettings;

    /**
     * Resolves the rig's connection settings through the testkit's own provider seam, acquiring the
     * winning provider at most once for the whole run (see the class Javadoc's "Provider lifecycle"
     * paragraph) and caching the result for every later call.
     *
     * <p>A failed acquisition is <b>not</b> cached: if the selected provider's {@code acquire()} throws,
     * nothing is remembered and the next call tries again from scratch — a transient failure (a Docker
     * daemon that was not up yet) is not turned into a permanent one for the rest of the run.
     *
     * @return the resolved connection settings, never {@code null}
     */
    public static synchronized @NotNull ConnectionSettings resolve() {
        if (cachedSettings == null) {
            TestDatabaseProvider selected = new TestDatabaseProviderSelector(candidates()).select();
            cachedSettings = acquireOrRelease(selected);
            acquiredProvider = selected;
            // Registered only once, on the first successful acquisition - a second resolve() call
            // never
            // reaches this branch, since cachedSettings is non-null by then. Idempotent for the
            // same
            // reason a container's own close() is documented idempotent: acquiredProvider.close()
            // is safe
            // to call even if the JVM's normal shutdown sequence somehow ran it more than once.
            Runtime.getRuntime()
                    .addShutdownHook(
                            new Thread(
                                    ItDatabaseSettings::releaseAcquiredProvider,
                                    "kekrop-database-it-rig-release"));
        }
        return cachedSettings;
    }

    /**
     * Acquires {@code selected}, releasing it again if the acquisition fails part way — the identical
     * defensive-release rule {@code KekropDatabaseExtension#acquireOrRelease} applies, needed here for
     * the same reason: {@link TestcontainersDatabaseProvider#acquire()} can start a container and then
     * still fail (a driver issue surfacing after the container itself came up), and a half-finished
     * acquisition must not leak one with nothing left holding a reference to it.
     */
    private static @NotNull ConnectionSettings acquireOrRelease(
            @NotNull TestDatabaseProvider selected) {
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

    /** The shutdown hook's own action: release whatever {@link #resolve()} acquired, if anything. */
    private static synchronized void releaseAcquiredProvider() {
        TestDatabaseProvider provider = acquiredProvider;
        if (provider != null) {
            provider.close();
        }
    }

    /**
     * Opens one fresh physical {@link Connection} against the resolved settings, through the testkit's
     * own {@link ConnectionSettings#openConnection}.
     *
     * <p>Not served from the pool {@link ItDataSource} builds: this is the entry point of the tests that
     * need their own physical connection (lock and race tests, a different role, a count of separate
     * connections, {@code DATABASE-IT-FIXTURE-6}); every other suite borrows from the pool through
     * {@link PostgresItExtension} or {@link ItDataSource}.
     *
     * <p>This rig keeps the two-step shape — resolve, then open — as a convenience for its own suites;
     * what it no longer keeps is a private copy of the testkit's {@code user != null} branch. Should the
     * testkit ever open a connection differently ({@code java.util.Properties}, timeouts, an {@code
     * ApplicationName}), this rig follows automatically instead of silently staying on the old path.
     *
     * @return a newly opened connection the caller owns and must close
     * @throws SQLException if the database cannot be reached — propagated unchanged, so an unreachable
     *                      database fails the test (and hence the {@code verify} build) with the
     *                      driver's own diagnostic; there is no auto-skip anywhere in this rig
     */
    public static @NotNull Connection open() throws SQLException {
        return resolve().openConnection();
    }

    private static @NotNull List<TestDatabaseProvider> candidates() {
        return List.of(
                new EnvironmentDatabaseProvider(
                        new EnvironmentDatabaseProvider.Binding(ENV_JDBC_URL, null),
                        new EnvironmentDatabaseProvider.Binding(ENV_USER, null),
                        new EnvironmentDatabaseProvider.Binding(ENV_PASSWORD, null),
                        System::getenv),
                new TestcontainersDatabaseProvider(TestcontainersDatabaseProvider.DEFAULT_IMAGE));
    }
}

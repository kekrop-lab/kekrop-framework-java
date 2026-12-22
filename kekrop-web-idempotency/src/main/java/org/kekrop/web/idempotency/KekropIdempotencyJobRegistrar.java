package org.kekrop.web.idempotency;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.logger.KekropLogger;
import org.kekrop.scheduler.KekropJobBuilder;
import org.kekrop.scheduler.KekropJobRegistrar;

/**
 * Contributes the expiry cleanup job through the {@link KekropJobRegistrar} ServiceLoader SPI
 * (WEB-IDEMPOTENCY-CLEANUP-1). The job runs at a fixed rate of {@code cleanup-interval-minutes}, hourly by
 * default (CLEANUP-2), and deletes the records whose keep-until has passed. Every node runs it and the
 * delete is idempotent, so no cluster-wide lock is needed (CLEANUP-3).
 */
public final class KekropIdempotencyJobRegistrar implements KekropJobRegistrar {

    /** The job id, the {@code job} tag of the scheduler metrics. */
    static final @NotNull String JOB_ID =
            KekropIdempotencyJobRegistrar.class.getName() + "#cleanup";

    private static final KekropLogger LOG =
            KekropLogger.getLogger(KekropIdempotencyJobRegistrar.class);

    private static final int MINUTES_PER_HOUR = 60;
    private static final int MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR;

    /**
     * Registers the cleanup job at the configured interval.
     *
     * @param jobs the scheduler's job collector, never {@code null}
     * @throws KekropIdempotencyException if the configuration holds a bad value (WEB-IDEMPOTENCY-CONFIG-2)
     */
    @Override
    public void register(@NotNull KekropJobBuilder jobs) {
        Objects.requireNonNull(jobs, "jobs");
        KekropIdempotencyConfig config = KekropIdempotencyConfigLoader.load(configClassLoader());
        int interval = config.cleanupIntervalMinutes();
        // Split into days, hours and minutes as @Every does; their sum is the period.
        int days = interval / MINUTES_PER_DAY;
        int hours = interval % MINUTES_PER_DAY / MINUTES_PER_HOUR;
        int minutes = interval % MINUTES_PER_HOUR;
        jobs.job(JOB_ID, days, hours, minutes, -1, -1, () -> cleanUp(config));
    }

    /**
     * The class loader the configuration is read through: the context class loader of the thread the
     * scheduler registers on, the one the scheduler itself discovers registrars through and that sees the
     * application's {@code kekrop.properties}. The JDK lets it be {@code null}; then the module's own class
     * loader is used, the one the lifecycle modules of the other framework modules read their configuration
     * through, so registration never fails on it and the other modules' jobs still start.
     */
    static @NotNull ClassLoader configClassLoader() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return context != null ? context : KekropIdempotencyJobRegistrar.class.getClassLoader();
    }

    private static void cleanUp(@NotNull KekropIdempotencyConfig config) {
        // Opening the store resolves the database at run time (it may have been reopened) and is
        // idempotent: the table is only created when absent.
        int deleted = KekropIdempotencyStore.open(config).deleteExpired();
        if (deleted > 0) {
            LOG.info("Idempotency cleanup deleted " + deleted + " expired record(s).");
        }
    }
}

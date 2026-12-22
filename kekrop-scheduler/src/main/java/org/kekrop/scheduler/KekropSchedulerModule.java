package org.kekrop.scheduler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropLifecycleException;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.logger.KekropLogger;

/**
 * The lifecycle module that runs the scheduled jobs (SCHEDULER-MODULE-1..8).
 *
 * <p>{@code init} discovers the {@link KekropJobRegistrar}s, validates every descriptor and logs one line per
 * job; it starts nothing. {@code started()} starts each job on its own virtual thread. {@code stopping()}
 * lets no new run start and waits, without a timeout, for every run in progress; it runs on every module
 * before any {@code shutdown()}, so a job never meets a module that has released its resources
 * (SCHEDULER-MODULE-7). Every node runs every job: there is no cluster-wide lock (SCHEDULER-MODULE-8).
 * Registered through {@code META-INF/services/org.kekrop.lifecycle.KekropModule} (SCHEDULER-STRUCTURE-3).
 */
public final class KekropSchedulerModule implements KekropModule {

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropSchedulerModule.class);

    static final String ID = "kekrop-scheduler";

    @NotNull private final SchedulerClock clock;

    // Guards the job list and the started flag; never held while waiting for a run to finish.
    @NotNull private final Object lock = new Object();
    @NotNull private List<JobDescriptor> validated = List.of();
    @NotNull private List<JobRunner> runners = List.of();
    private boolean started;
    // stopping() is terminal: a started() after it must not bring jobs back.
    private boolean stoppingBegun;

    private volatile boolean ready;

    /** Used by {@link ServiceLoader}: the real clock. */
    public KekropSchedulerModule() {
        this(new SystemSchedulerClock());
    }

    /** The test seam (SCHEDULER-TIMING-5). */
    KekropSchedulerModule(@NotNull SchedulerClock clock) {
        this.clock = clock;
    }

    /** {@inheritDoc} Always {@code kekrop-scheduler}; the module declares no {@code after()} constraint. */
    @Override
    public @NotNull String id() {
        return ID;
    }

    /**
     * Discovers the registrars, validates every descriptor and logs one line per job; starts no thread and
     * runs no job (SCHEDULER-MODULE-2). No jobs is not an error.
     *
     * @param registry not read by this module
     * @throws KekropLifecycleException if registrar discovery or a {@code register} call fails, if a
     *                                  descriptor breaks a validation rule (the message names the job id and
     *                                  the rule), or if two descriptors share a job id (the message names the id)
     */
    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        KekropJobBuilder builder = new KekropJobBuilder();
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        try {
            for (KekropJobRegistrar registrar :
                    ServiceLoader.load(KekropJobRegistrar.class, classLoader)) {
                builder.from(registrar);
                registrar.register(builder);
            }
        } catch (RuntimeException | ServiceConfigurationError e) {
            throw new KekropLifecycleException("Job registrar discovery failed: " + e, e);
        }

        // A registrar is a trust boundary (SCHEDULER-VALIDATION-2): generated and hand-written ones
        // alike.
        Map<String, JobDescriptor> byId = new LinkedHashMap<>();
        for (JobDescriptor job : builder.descriptors()) {
            String violation = job.violation();
            if (violation != null) {
                throw new KekropLifecycleException(
                        "Invalid scheduled job '"
                                + job.id()
                                + "' from "
                                + job.source()
                                + ": "
                                + violation
                                + ".");
            }
            String id = job.id();
            JobDescriptor earlier = byId.putIfAbsent(id, job);
            if (earlier != null) {
                throw new KekropLifecycleException(
                        "Duplicate scheduled job id '"
                                + id
                                + "' from "
                                + earlier.source()
                                + " and "
                                + job.source()
                                + ": a job id must be unique.");
            }
        }

        if (byId.isEmpty()) {
            LOG.info("Scheduler: no scheduled jobs.");
        }
        for (JobDescriptor job : byId.values()) {
            LOG.info("Scheduler: job '" + job.id() + "' " + job.describeSchedule() + ".");
        }
        synchronized (lock) {
            validated = List.copyOf(byId.values());
        }
    }

    /**
     * Starts every validated job on its own virtual thread and then reports {@link #ready()}. A no-op when
     * called again, and after {@link #stopping()} has begun (that one never starts a job and throws nothing).
     */
    @Override
    public void started() {
        synchronized (lock) {
            if (started || stoppingBegun) {
                return;
            }
            List<JobRunner> created = new ArrayList<>(validated.size());
            for (JobDescriptor job : validated) {
                created.add(new JobRunner(job, clock));
            }
            runners = List.copyOf(created);
            started = true;
            for (JobRunner runner : created) {
                runner.start();
            }
            ready = true;
        }
    }

    /**
     * Starts no further run, wakes the jobs that are waiting for a tick and blocks, without a timeout, until
     * every job thread has ended; a run in progress is neither interrupted nor abandoned (SCHEDULER-MODULE-4).
     * Terminal: reports {@link #ready()} {@code false} from here on. Returns at once when {@code started()}
     * never ran. If the calling thread is interrupted meanwhile, it keeps waiting and re-asserts the interrupt
     * flag before returning. Throws nothing.
     */
    @Override
    public void stopping() {
        List<JobRunner> toStop;
        synchronized (lock) {
            ready = false;
            stoppingBegun = true;
            toStop = runners;
        }
        for (JobRunner runner : toStop) {
            runner.stop();
        }
        boolean interrupted = false;
        for (JobRunner runner : toStop) {
            while (true) {
                try {
                    runner.awaitEnd();
                    break;
                } catch (InterruptedException e) {
                    // No timeout by contract: keep waiting for the run, hand the interrupt back
                    // afterwards.
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    // Intentional no-op SPI override: stopping() already ended everything (LoggableHandler
    // precedent).
    @SuppressWarnings("EmptyMethod")
    @Override
    public void shutdown() {
        // Everything ended in stopping() (SCHEDULER-MODULE-5).
    }

    /**
     * {@code true} from a successful {@link #started()} (also with no jobs) until {@link #stopping()}
     * begins, {@code false} at every other time (SCHEDULER-MODULE-6). Thread-safe, never throws.
     */
    @Override
    public boolean ready() {
        return ready;
    }
}

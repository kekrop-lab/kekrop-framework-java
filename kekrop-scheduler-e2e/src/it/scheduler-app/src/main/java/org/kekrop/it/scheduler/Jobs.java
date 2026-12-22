package org.kekrop.it.scheduler;

import java.util.concurrent.TimeUnit;

import org.kekrop.scheduler.Every;

/**
 * The application's scheduled jobs. Every job declares the shortest period, one minute: the scheduler's clock
 * seam is out of reach of an application (SCHEDULER-E2E-MECHANISM-6), so the suite relies only on the immediate
 * first run and never waits for a second tick.
 */
public final class Jobs {

    public static final String HEALTHY = Jobs.class.getName() + "#healthy";
    public static final String FAILING = Jobs.class.getName() + "#failing";
    public static final String SLOW = Jobs.class.getName() + "#slow";

    private Jobs() {
    }

    @Every(minutes = 1)
    static void healthy() {
        RunRecord.add(HEALTHY, RunRecord.RUN_START);
        RunRecord.add(HEALTHY, RunRecord.RUN_END);
    }

    @Every(minutes = 1)
    static void failing() throws Exception {
        RunRecord.add(FAILING, RunRecord.RUN_START);
        RunRecord.add(FAILING, RunRecord.RUN_END);
        throw new Exception("e2e job failure");
    }

    /**
     * Stays in progress until the suite opens the gate. The bound exists only for an abnormally killed suite
     * (the suite's {@code @AfterAll} always opens the gate), so it is far above any realistic suite time and a
     * stalled runner cannot end the run before the suite shuts the application down.
     */
    @Every(minutes = 1)
    static void slow() throws InterruptedException {
        RunRecord.add(SLOW, RunRecord.RUN_START);
        RunRecord.slowGate().await(10, TimeUnit.MINUTES);
        RunRecord.add(SLOW, RunRecord.RUN_END);
    }
}

package org.kekrop.it.scheduler;

import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * The test module beside the scheduler (SCHEDULER-E2E-MECHANISM-5): records the moment each of its lifecycle
 * methods returns. It is {@code first()}, so it initializes before and shuts down after every other module: its
 * {@code stopping()} moment is therefore later than the scheduler's {@code stopping()} return.
 */
public final class RecorderModule implements KekropModule {

    public static final String ID = "scheduler-e2e-recorder";

    @Override
    public @NotNull String id() {
        return ID;
    }

    @Override
    public boolean first() {
        return true;
    }

    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        RunRecord.add(ID, RunRecord.INIT);
    }

    @Override
    public void started() {
        RunRecord.add(ID, RunRecord.STARTED);
    }

    @Override
    public void stopping() {
        RunRecord.add(ID, RunRecord.STOPPING);
    }

    @Override
    public void shutdown() {
        RunRecord.add(ID, RunRecord.SHUTDOWN);
    }
}

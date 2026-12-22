package org.kekrop.scheduler;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Collects the job descriptors that {@link KekropJobRegistrar}s contribute (SCHEDULER-REGISTRAR-2).
 *
 * <p>The builder records what it is given and rejects nothing: a registrar is a trust boundary, so the
 * scheduler module validates every descriptor at startup (SCHEDULER-VALIDATION-2) and that is where a
 * broken one fails, naming the job id and the rule.
 *
 * <p>The scheduler module creates one builder per startup and hands it to every registrar; the constructor is
 * not public. Not thread-safe: a registrar uses it only inside its {@code register} call, on the calling
 * thread; keeping it beyond that call is unsupported.
 */
public final class KekropJobBuilder {

    @NotNull private final List<JobDescriptor> jobs = new ArrayList<>();

    @NotNull private String source = "unknown registrar";

    KekropJobBuilder() {}

    /**
     * Adds one job. The parameters are {@code @Nullable} only because they are validated later, at
     * startup, instead of here: a blank id, a missing {@code run}, a schedule that breaks the {@code @Every}
     * rules or an id shared with another job fails startup with a {@code KekropLifecycleException}
     * (SCHEDULER-VALIDATION-2, SCHEDULER-VALIDATION-3), and this method itself never throws for them.
     *
     * @param id       the job id, non-blank and unique across all registrars; the generated registrar uses the
     *                 declaring class's binary name, a hash sign and the method name, and the id is the
     *                 {@code job} tag of the scheduler metrics (SCHEDULER-REGISTRAR-2)
     * @param days     the {@code @Every} {@code days} value
     * @param hours    the {@code @Every} {@code hours} value
     * @param minutes  the {@code @Every} {@code minutes} value
     * @param atHour   the {@code @Every} {@code atHour} value, {@code -1} when unset
     * @param atMinute the {@code @Every} {@code atMinute} value, {@code -1} when unset
     * @param run      what one run executes; it runs on the job's own virtual thread, never in parallel with
     *                 itself
     * @return this builder, for chaining
     */
    public @NotNull KekropJobBuilder job(
            @Nullable String id,
            int days,
            int hours,
            int minutes,
            int atHour,
            int atMinute,
            @Nullable Runnable run) {
        jobs.add(new JobDescriptor(id, days, hours, minutes, atHour, atMinute, run, source));
        return this;
    }

    /** Names the registrar whose descriptors follow, for the messages of a failed validation. */
    void from(@NotNull KekropJobRegistrar registrar) {
        source = registrar.getClass().getName();
    }

    @NotNull
    List<JobDescriptor> descriptors() {
        return List.copyOf(jobs);
    }
}

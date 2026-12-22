package org.kekrop.scheduler;

import java.util.List;

/**
 * Test-only door into {@link KekropJobBuilder}, whose constructor and descriptor list are package-private
 * on purpose (only the scheduler module builds one). Lives in the scheduler's own package so the handler's
 * tests can hand a REAL builder to a generated registrar and read back what it contributed.
 */
public final class JobBuilderAccess {

    /** One contributed descriptor, as plain values. */
    public record Job(
            String id, int days, int hours, int minutes, int atHour, int atMinute, Runnable run) {}

    private JobBuilderAccess() {}

    /** A fresh, real builder. */
    public static KekropJobBuilder newBuilder() {
        return new KekropJobBuilder();
    }

    /** What {@code builder} holds so far, in contribution order. */
    public static List<Job> jobs(KekropJobBuilder builder) {
        return builder.descriptors().stream()
                .map(d ->
                        new Job(
                                d.id(),
                                d.days(),
                                d.hours(),
                                d.minutes(),
                                d.atHour(),
                                d.atMinute(),
                                d.run()))
                .toList();
    }
}

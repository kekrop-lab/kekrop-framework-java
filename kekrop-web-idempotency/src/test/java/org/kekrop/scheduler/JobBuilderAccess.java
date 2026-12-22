package org.kekrop.scheduler;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Test-only door into {@link KekropJobBuilder}, whose constructor and descriptor list are package-private
 * on purpose (only the scheduler module builds one). It sits in the scheduler's own package, in this
 * module's test tree, so a test can hand a REAL builder to the module's registrar and read back what it
 * contributed, as {@code kekrop-scheduler-handler}'s tests do.
 */
public final class JobBuilderAccess {

    /** One contributed descriptor, as plain values. */
    public record Job(
            String id, int days, int hours, int minutes, int atHour, int atMinute, Runnable run) {

        /** The fixed-rate step of the job in minutes: days, hours and minutes added up. */
        public long periodMinutes() {
            return days * 24L * 60L + hours * 60L + minutes;
        }
    }

    private JobBuilderAccess() {}

    /** A fresh, real builder. */
    public static @NotNull KekropJobBuilder newBuilder() {
        return new KekropJobBuilder();
    }

    /** What {@code builder} holds so far, in contribution order. */
    public static @NotNull List<Job> jobs(@NotNull KekropJobBuilder builder) {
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

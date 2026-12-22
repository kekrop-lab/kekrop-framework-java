package org.kekrop.scheduler;

import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One job as a registrar contributed it, before validation (SCHEDULER-REGISTRAR-2).
 *
 * @param source the class name of the contributing registrar, for messages
 */
record JobDescriptor(
        @Nullable String id,
        int days,
        int hours,
        int minutes,
        int atHour,
        int atMinute,
        @Nullable Runnable run,
        @NotNull String source) {

    static final int UNSET = -1;

    /**
     * The first broken rule of SCHEDULER-VALIDATION-1, or {@code null} when the descriptor is valid.
     */
    @Nullable
    String violation() {
        if (id == null || id.isBlank()) {
            return "the job id is blank";
        }
        if (run == null) {
            return "the job has no Runnable";
        }
        if (days < 0 || hours < 0 || minutes < 0) {
            return "days, hours and minutes must not be negative (days="
                    + days
                    + ", hours="
                    + hours
                    + ", minutes="
                    + minutes
                    + ")";
        }
        if (days == 0 && hours == 0 && minutes == 0) {
            return "at least one of days, hours and minutes must be greater than 0";
        }
        if (atHour != UNSET) {
            if (atHour < 0 || atHour > 23) {
                return "atHour must be 0-23 when set (atHour=" + atHour + ")";
            }
            if (days == 0) {
                return "atHour is allowed only with days > 0";
            }
        }
        if (atMinute != UNSET) {
            if (atMinute < 0 || atMinute > 59) {
                return "atMinute must be 0-59 when set (atMinute=" + atMinute + ")";
            }
            if (atHour == UNSET) {
                return "atMinute is allowed only with atHour set";
            }
        }
        return null;
    }

    /** The fixed-rate step: days + hours + minutes (SCHEDULER-TIMING-3). Valid descriptors only. */
    @NotNull
    Duration period() {
        return Duration.ofDays(days).plusHours(hours).plusMinutes(minutes);
    }

    boolean anchored() {
        return atHour != UNSET;
    }

    /** A one-line schedule for the startup log. */
    @NotNull
    String describeSchedule() {
        StringBuilder text = new StringBuilder("every");
        if (days > 0) {
            text.append(' ').append(days).append('d');
        }
        if (hours > 0) {
            text.append(' ').append(hours).append('h');
        }
        if (minutes > 0) {
            text.append(' ').append(minutes).append('m');
        }
        if (anchored()) {
            text.append(
                    String.format(" at %02d:%02d UTC", atHour, atMinute == UNSET ? 0 : atMinute));
        } else {
            text.append(", first run at start");
        }
        return text.toString();
    }
}

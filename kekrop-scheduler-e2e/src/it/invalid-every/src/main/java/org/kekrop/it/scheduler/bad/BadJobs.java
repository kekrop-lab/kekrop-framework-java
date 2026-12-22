package org.kekrop.it.scheduler.bad;

import org.kekrop.scheduler.Every;

/** Fails the build on purpose: atMinute is only valid together with atHour. */
public final class BadJobs {

    private BadJobs() {
    }

    @Every(minutes = 1, atMinute = 30)
    public static void brokenSchedule() {
        // Never built into an application.
    }
}

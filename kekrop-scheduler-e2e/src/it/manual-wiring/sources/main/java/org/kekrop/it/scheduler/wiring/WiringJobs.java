package org.kekrop.it.scheduler.wiring;

import org.kekrop.scheduler.Every;

/** The jobs both modules of the manual-wiring sandbox compile from the same source. */
public final class WiringJobs {

    private WiringJobs() {
    }

    @Every(minutes = 1)
    static void everyMinute() {
    }

    @Every(hours = 1)
    static void everyHour() {
    }
}

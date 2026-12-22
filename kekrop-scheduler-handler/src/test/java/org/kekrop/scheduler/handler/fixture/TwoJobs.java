package org.kekrop.scheduler.handler.fixture;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.scheduler.Every;

/** Two valid jobs in one class; the calls are recorded so a test can see which method a Runnable ran. */
public final class TwoJobs {

    public static final List<String> CALLS = new ArrayList<>();

    private TwoJobs() {}

    @Every(days = 1, atHour = 3, atMinute = 30)
    public static void daily() {
        CALLS.add("daily");
    }

    @Every(hours = 2)
    public static void hourly() {
        CALLS.add("hourly");
    }

    /** Not a job: no annotation, so it contributes nothing. */
    public static void helper() {
        CALLS.add("helper");
    }
}

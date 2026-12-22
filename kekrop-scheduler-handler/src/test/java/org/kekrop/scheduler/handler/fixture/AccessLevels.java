package org.kekrop.scheduler.handler.fixture;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.scheduler.Every;

/** One job per non-private access level (SCHEDULER-HANDLER-VALIDATION-5): all of them are accepted. */
public class AccessLevels {

    public static final List<String> CALLS = new ArrayList<>();

    @Every(minutes = 1)
    public static void publicJob() {
        CALLS.add("public");
    }

    @Every(minutes = 2)
    protected static void protectedJob() {
        CALLS.add("protected");
    }

    @Every(minutes = 3)
    static void packagePrivateJob() {
        CALLS.add("package-private");
    }
}

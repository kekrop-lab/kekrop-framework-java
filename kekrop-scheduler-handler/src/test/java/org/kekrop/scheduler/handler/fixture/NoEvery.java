package org.kekrop.scheduler.handler.fixture;

/** A class with no {@code @Every} method: nothing is generated for it (SCHEDULER-HANDLER-REGISTRAR-6). */
public final class NoEvery {

    private NoEvery() {}

    public static void plain() {}
}

package org.kekrop.scheduler.handler.fixture;

import org.kekrop.scheduler.Every;

/** Static {@code @Every} methods declared in an interface, an enum and a record. */
public final class Shapes {

    private Shapes() {}

    /** An interface declaring a static job. */
    public interface InInterface {
        @Every(minutes = 1)
        static void job() {}
    }

    /** An enum declaring a static job. */
    public enum InEnum {
        ONE;

        @Every(minutes = 1)
        static void job() {}
    }

    /** A record declaring a static job. */
    public record InRecord(int value) {
        @Every(minutes = 1)
        static void job() {}
    }
}

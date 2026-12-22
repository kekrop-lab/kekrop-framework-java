package org.kekrop.scheduler.handler.fixture;

import org.kekrop.scheduler.Every;

/**
 * One nested class per rule the build rejects; each holds a single {@code @Every} method named
 * {@code job} that breaks exactly that rule.
 */
public final class Rejected {

    private Rejected() {}

    /** SCHEDULER-HANDLER-VALIDATION-2. */
    public static final class NotStatic {
        @Every(minutes = 1)
        void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-3, primitive return. */
    public static final class ReturnsInt {
        @Every(minutes = 1)
        static int job() {
            return 1;
        }
    }

    /** SCHEDULER-HANDLER-VALIDATION-3, reference return. */
    public static final class ReturnsObject {
        @Every(minutes = 1)
        static String job() {
            return "x";
        }
    }

    /** SCHEDULER-HANDLER-VALIDATION-4. */
    public static final class HasParameter {
        @Every(minutes = 1)
        static void job(String ignored) {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-5. */
    public static final class PrivateJob {
        @Every(minutes = 1)
        @SuppressWarnings("unused")
        private static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-6: a bare {@code @Every}. */
    public static final class EmptyPeriod {
        @Every
        static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-7: negative days next to a positive period. */
    public static final class NegativeDays {
        @Every(days = -1, hours = 2)
        static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-7: negative minutes. */
    public static final class NegativeMinutes {
        @Every(hours = 1, minutes = -5)
        static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-8: anchor hour with a period of hours only. */
    public static final class AtHourWithoutDays {
        @Every(hours = 5, minutes = 5, atHour = 3)
        static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-9: above 23. */
    public static final class AtHourTooHigh {
        @Every(days = 1, atHour = 24)
        static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-9: below the unset value. */
    public static final class AtHourTooLow {
        @Every(days = 1, atHour = -2)
        static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-10. */
    public static final class AtMinuteWithoutAtHour {
        @Every(days = 1, atMinute = 5)
        static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-11: above 59. */
    public static final class AtMinuteTooHigh {
        @Every(days = 1, atHour = 1, atMinute = 60)
        static void job() {}
    }

    /** SCHEDULER-HANDLER-VALIDATION-11: below the unset value. */
    public static final class AtMinuteTooLow {
        @Every(days = 1, atHour = 1, atMinute = -2)
        static void job() {}
    }

    /** Several violations: the first method in declaration order is the one reported; the valid one gets nothing. */
    public static final class Several {
        @Every(minutes = 1)
        static void fine() {}

        @Every(minutes = 1)
        void first() {}

        @Every
        static void second() {}
    }
}

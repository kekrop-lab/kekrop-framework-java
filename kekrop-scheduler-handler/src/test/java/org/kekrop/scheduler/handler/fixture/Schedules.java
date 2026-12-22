package org.kekrop.scheduler.handler.fixture;

import org.kekrop.scheduler.Every;

/** Every allowed schedule combination (SCHEDULER-HANDLER-VALIDATION-12) and the edge values 0, 23 and 59. */
public final class Schedules {

    private Schedules() {}

    @Every(days = 3)
    static void onlyDays() {}

    @Every(hours = 4)
    static void onlyHours() {}

    @Every(minutes = 15)
    static void onlyMinutes() {}

    @Every(days = 1, hours = 2, minutes = 3)
    static void mixed() {}

    @Every(days = 1, atHour = 0)
    static void midnight() {}

    @Every(days = 2, atHour = 23, atMinute = 59)
    static void lastMinuteOfTheDay() {}

    @Every(days = 1, atHour = 6, atMinute = 0)
    static void explicitMinuteZero() {}

    @Every(days = 1, hours = 5, atHour = 8)
    static void daysWithHoursAndAnchor() {}
}

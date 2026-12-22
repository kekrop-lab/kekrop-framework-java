package org.kekrop.scheduler;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/**
 * Marks a static method as a scheduled job (SCHEDULER-ANNOTATION-1). The method must be static, {@code void},
 * parameterless and not private (SCHEDULER-ANNOTATION-4).
 *
 * <p>The period is {@code days + hours + minutes} (SCHEDULER-ANNOTATION-2): {@code hours = 1, minutes = 30}
 * is ninety minutes. {@code atHour[:atMinute]} anchors the runs to that UTC time of day; {@code atMinute}
 * unset with {@code atHour} set means minute {@code 0}. Every time is UTC: there is no time zone and no
 * daylight-saving handling. The schedule lives here only and is never read from configuration.
 *
 * <p>Timing: a job without {@code atHour} runs at once when the scheduler starts it and then at a fixed rate of
 * one period (SCHEDULER-TIMING-1); a job with {@code atHour} first runs at the next matching UTC instant and
 * runs nothing at start (SCHEDULER-TIMING-2). At most one run of a job is in progress: a tick that falls during
 * a run is skipped, never queued (SCHEDULER-TIMING-4). An {@link Exception} thrown by a run is logged and the
 * next tick still follows the schedule; an {@link Error} ends that job for good (SCHEDULER-FAILURE-1,
 * SCHEDULER-FAILURE-3). Every node of a deployment runs every job (SCHEDULER-MODULE-8).
 *
 * <p>Validity rules (SCHEDULER-VALIDATION-1):
 * <ul>
 *   <li>at least one of {@code days}, {@code hours}, {@code minutes} is greater than {@code 0}, and none is
 *       negative;</li>
 *   <li>{@code atHour} ({@code 0}-{@code 23}) is allowed only with {@code days > 0};</li>
 *   <li>{@code atMinute} ({@code 0}-{@code 59}) is allowed only with {@code atHour} set.</li>
 * </ul>
 * The build-time handler checks these rules and the method shape and fails the build on a violation; the
 * scheduler module checks the rules again at startup, because a registrar is a trust boundary. The {@link KekropTrigger} marker lets the engine
 * report a build in which no loaded handler serves this annotation (SCHEDULER-ANNOTATION-5).
 */
@Documented
@KekropTrigger
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface Every {

    /** Whole days of the period, {@code 0} by default. */
    int days() default 0;

    /** Whole hours of the period, {@code 0} by default. */
    int hours() default 0;

    /** Whole minutes of the period, {@code 0} by default. */
    int minutes() default 0;

    /** UTC hour of day ({@code 0}-{@code 23}) the runs are anchored to; {@code -1} means unset. */
    int atHour() default -1;

    /** UTC minute ({@code 0}-{@code 59}) of the anchor; {@code -1} means unset (minute 0 with an anchor hour). */
    int atMinute() default -1;
}

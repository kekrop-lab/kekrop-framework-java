package org.kekrop.scheduler.handler;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.annotation.parameter.map.ReadOnlyKekropAnnotationParameterMap;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType;

/**
 * One validated {@code @Every} method: its job id and the five schedule members exactly as written in the
 * annotation (an unset {@code atHour} or {@code atMinute} stays {@code -1}).
 *
 * <p>{@link #allOf} is the build-time check of SCHEDULER-HANDLER-VALIDATION-1 to -12: the first rule a method
 * breaks fails the build with an {@link EngineException} naming the declaring class, the method and the
 * rule. The same rules are checked again by the scheduler at startup (SCHEDULER-VALIDATION-2); this is the
 * earlier, cheaper place to fail.
 *
 * @param jobId       {@code <declaring class binary name>#<method name>} (SCHEDULER-HANDLER-REGISTRAR-4); a nested
 *                   class keeps its {@code $}
 * @param methodName  the static method the job's {@code Runnable} calls
 * @param days        the {@code days} member
 * @param hours       the {@code hours} member
 * @param minutes     the {@code minutes} member
 * @param atHour      the {@code atHour} member, {@code -1} when unset
 * @param atMinute    the {@code atMinute} member, {@code -1} when unset
 */
record JobSpec(
        @NotNull String jobId,
        @NotNull String methodName,
        int days,
        int hours,
        int minutes,
        int atHour,
        int atMinute) {

    /** The member value meaning "not set" (SCHEDULER-ANNOTATION-1). */
    private static final int UNSET = -1;

    /**
     * Validates every trigger of {@code classQName} and returns one spec per method, in declaration order.
     * Nothing is returned, and so nothing generated, when any method breaks a rule.
     *
     * @param classQName the declaring class's binary name, never {@code null}
     * @param triggers   the class's {@code @Every} methods, never {@code null}
     * @return the specs, never {@code null}
     * @throws EngineException for the first method (in declaration order) that breaks a rule
     */
    @NotNull
    static List<JobSpec> allOf(@NotNull String classQName, @NotNull List<MethodTrigger> triggers) {
        return triggers.stream().map(trigger -> of(classQName, trigger)).toList();
    }

    @NotNull
    private static JobSpec of(@NotNull String classQName, @NotNull MethodTrigger trigger) {
        KekropPlainMethod method = trigger.method();
        String name = method.getName();

        // The generated registrar is a separate class and cannot call a private method
        // (VALIDATION-5);
        // every other access level is reachable from the same package, so it passes.
        if (method.getModifierList().getAccessLevel() == AccessLevel.PRIVATE) {
            throw violation(
                    classQName,
                    name,
                    "an @Every method must not be private: the generated registrar is "
                            + "a separate class and cannot call it. Make it package-private, protected or public");
        }
        // The Runnable calls the method without an instance (VALIDATION-2).
        if (!method.isStatic()) {
            throw violation(
                    classQName,
                    name,
                    "an @Every method must be static: the job runs without an "
                            + "instance of the class. Add 'static'");
        }
        if (!isVoid(method)) {
            throw violation(
                    classQName,
                    name,
                    "an @Every method must return void: a job's result is discarded. "
                            + "Change the return type to void");
        }
        if (!method.getParameterList().isEmpty()) {
            throw violation(
                    classQName,
                    name,
                    "an @Every method must take no parameters: the job is run with "
                            + "no arguments. Remove the parameters");
        }

        ReadOnlyKekropAnnotationParameterMap values = trigger.annotation().getValues();
        int days = read(values, "days", 0);
        int hours = read(values, "hours", 0);
        int minutes = read(values, "minutes", 0);
        int atHour = read(values, "atHour", UNSET);
        int atMinute = read(values, "atMinute", UNSET);

        if (days < 0 || hours < 0 || minutes < 0) {
            throw violation(
                    classQName,
                    name,
                    "days, hours and minutes must not be negative (got days="
                            + days
                            + ", hours="
                            + hours
                            + ", minutes="
                            + minutes
                            + ")");
        }
        if (days == 0 && hours == 0 && minutes == 0) {
            throw violation(
                    classQName,
                    name,
                    "at least one of days, hours and minutes must be greater than 0: "
                            + "the period would be empty");
        }
        if (atHour != UNSET) {
            // atHour anchors a time of day, which only a period of whole days has; hours or minutes
            // alone
            // do not make it meaningful (VALIDATION-8).
            // days is already known non-negative above, so == 0 is exactly the "not greater than 0"
            // case.
            if (days == 0) {
                throw violation(
                        classQName,
                        name,
                        "atHour is allowed only with days greater than 0 (got days="
                                + days
                                + ", atHour="
                                + atHour
                                + ")");
            }
            if (atHour < 0 || atHour > 23) {
                throw violation(
                        classQName, name, "atHour must be between 0 and 23 (got " + atHour + ")");
            }
        }
        if (atMinute != UNSET) {
            if (atHour == UNSET) {
                throw violation(
                        classQName,
                        name,
                        "atMinute is allowed only together with atHour (got atMinute="
                                + atMinute
                                + " and no atHour)");
            }
            if (atMinute < 0 || atMinute > 59) {
                throw violation(
                        classQName,
                        name,
                        "atMinute must be between 0 and 59 (got " + atMinute + ")");
            }
        }
        return new JobSpec(classQName + "#" + name, name, days, hours, minutes, atHour, atMinute);
    }

    private static boolean isVoid(@NotNull KekropPlainMethod method) {
        KekropType returnType = method.getReturnType().getType();
        return returnType instanceof KekropSimpleType simple
                && simple.is(KekropSimpleType.SimpleTypeEnum.VOID);
    }

    /** Reads an int member; a member left at its default is absent from the stored value map. */
    private static int read(
            @NotNull ReadOnlyKekropAnnotationParameterMap values,
            @NotNull String key,
            int defaultValue) {
        KekropAnnotationParameter parameter = values.get(key);
        return parameter == null ? defaultValue : ((Number) parameter.getValue()).intValue();
    }

    @NotNull
    private static EngineException violation(
            @NotNull String classQName, @NotNull String methodName, @NotNull String rule) {
        return new EngineException(
                "Invalid @Every on method '"
                        + methodName
                        + "' of class '"
                        + classQName
                        + "': "
                        + rule
                        + ".");
    }
}

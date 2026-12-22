package org.kekrop.engine.member;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A test feature annotation for the member-level dispatch oracle, owned by
 * {@link MethodMarkedHandler}. It targets <b>both</b> {@link ElementType#TYPE} and
 * {@link ElementType#METHOD} so the same annotation/handler pair can be placed either at class level
 * (the positive control, {@link TypeMarkedTarget}) or on a single method ({@link MethodMarkedTarget},
 * the member-level case under test) — isolating the difference to the <i>site</i> of the annotation.
 * <p>
 * Retention is {@code RUNTIME} so it is unambiguously present in the compiled bytecode; the engine
 * matches it <b>by name</b> through the Class-File API and never classloads it.
 * <p>
 * The slice adds a single {@code int} member, {@link #magic()}, so a member-level trigger carries
 * an observable annotation <i>parameter</i>. A handler reading {@code ctx.triggeringMethods()} can then
 * prove it read the <b>right</b> method's annotation instance (not merely that a trigger exists) by
 * echoing this value; the reload oracle asserts the echoed constant. It has a default so class-level uses
 * (e.g. {@code TypeMarkedTarget}) need not supply it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface MethodMarked {

    /**
     * An arbitrary marker value carried by a member-level trigger, echoed by the handler as the
     * return constant of a generated method so the reload oracle can assert the handler read this exact
     * annotation instance's parameter.
     *
     * @return the marker value; defaults to {@code 0}
     */
    int magic() default 0;
}

package org.kekrop.engine.member;

/**
 * The class-level positive control for the dispatch oracle: it carries {@link MethodMarked} at
 * <b>class</b> level, exactly like today's class-level targets. Its role is to prove the fixture and
 * handler are wired correctly — the same {@link MethodMarkedHandler} fires and adds {@code kekropTouched()}
 * — so that a member-level test failure is attributable specifically to the annotation's <i>site</i>
 * (on a method), not to a broken handler or fixture.
 * <p>
 * It is a top-level public class so its compiled {@code .class} is self-contained, carrying the implicit
 * public no-arg constructor as a real opaque method body.
 */
@MethodMarked
public class TypeMarkedTarget {}

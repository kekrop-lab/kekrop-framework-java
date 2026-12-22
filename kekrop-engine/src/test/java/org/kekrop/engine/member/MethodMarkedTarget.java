package org.kekrop.engine.member;

/**
 * The member-level target for the dispatch oracle: it carries {@link MethodMarked} on a
 * <b>method</b> only, with <b>no</b> class-level annotation. So the probe-first pre-filter selects the
 * class (the probe scans all declaration sites), the model is built, yet class-level handler matching
 * finds nothing — the very gap this task pins: {@link MethodMarkedHandler} must still be selected and
 * fire, adding {@code kekropTouched()}.
 * <p>
 * It is a top-level public class so its compiled {@code .class} is self-contained, carrying the implicit
 * public no-arg constructor as a real opaque method body (letting the reload oracle instantiate it
 * reflectively once the handler's method is added).
 * <p>
 * For the trigger-SPI oracle the carrier method {@link #existing()} carries {@code @MethodMarked}
 * with an explicit {@link MethodMarked#magic()} of {@link #MAGIC}, and a second, <b>un-annotated</b> method
 * {@link #untouched()} is present so {@code ctx.triggeringMethods()} must return <i>only</i> the annotated
 * method (proving it filters by annotation name, not "every declared method").
 */
// The carrier methods are intentionally empty: they exist only as annotated/plain scan targets read
// as
// compiled bytecode by the engine; their bodies are irrelevant to the oracle.
@SuppressWarnings("EmptyMethod")
public class MethodMarkedTarget {

    /** The {@link MethodMarked#magic()} value on {@link #existing()}; the reload oracle asserts it. */
    public static final int MAGIC = 42;

    @MethodMarked(magic = MAGIC)
    public void existing() {
        // A trivial carrier method for the member-level annotation; its body is irrelevant to the
        // oracle.
    }

    public void untouched() {
        // A second declared method WITHOUT @MethodMarked: triggeringMethods() must exclude it.
    }
}

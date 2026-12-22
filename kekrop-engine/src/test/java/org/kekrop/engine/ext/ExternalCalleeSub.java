package org.kekrop.engine.ext;

/**
 * The subclass half of the walk-up fixture pair: it declares <b>no</b> methods of its own, so a call
 * whose owner is {@code ExternalCalleeSub} can only be resolved by walking up to
 * {@link ExternalCalleeBase}. Pins the resolver's superclass walk-up for finding the method and
 * determining {@code static}.
 */
public class ExternalCalleeSub extends ExternalCalleeBase {

    public ExternalCalleeSub() {}
}

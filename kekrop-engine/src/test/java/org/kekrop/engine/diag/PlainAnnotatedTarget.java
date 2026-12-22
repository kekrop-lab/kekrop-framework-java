package org.kekrop.engine.diag;

/**
 * A fixture class carrying only the ordinary {@link PlainMarker} annotation (NOT a {@code @KekropTrigger}).
 * It is the no-false-positive oracle for the diagnostic: present on the cheap path (no handled
 * annotation), its annotation is not a trigger, so the engine must emit <b>no</b> WARN for it.
 * <p>
 * The class is never instantiated; only its compiled bytes are read by the engine's probe.
 */
@PlainMarker
public class PlainAnnotatedTarget {}

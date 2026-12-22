package org.kekrop.engine.diag;

/**
 * A fixture class carrying the {@code @KekropTrigger}-marked {@link TriggerMarked} annotation but matched
 * by <b>no</b> loaded handler. Staged into the engine's input folder, it is the class the diagnostic
 * must flag: the cheap-path early-exit (no handled annotation) inspects the leftover annotation, finds the
 * trigger marker, and emits exactly one WARN naming {@link TriggerMarked}'s FQN.
 * <p>
 * The class is never instantiated; only its compiled bytes are read by the engine's probe.
 */
@TriggerMarked
public class TriggerTarget {}

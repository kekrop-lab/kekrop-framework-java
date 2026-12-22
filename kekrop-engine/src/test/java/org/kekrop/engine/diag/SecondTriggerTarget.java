package org.kekrop.engine.diag;

/**
 * A second fixture class carrying the same {@code @KekropTrigger}-marked {@link TriggerMarked} annotation,
 * with no loaded handler. Staged alongside {@link TriggerTarget}, it drives the per-FQN dedup invariant:
 * two classes carrying the same unhandled trigger annotation must produce exactly <b>one</b> WARN within a
 * run, not one per class.
 * <p>
 * The class is never instantiated; only its compiled bytes are read by the engine's probe.
 */
@TriggerMarked
public class SecondTriggerTarget {}

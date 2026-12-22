package org.kekrop.engine.chain;

/**
 * The single-match target for the oracle: it carries only {@link OrderZ}. With both
 * {@link AppendAHandler} and {@link AppendBHandler} loaded, only {@code AppendAHandler} matches, so the
 * regenerated class must gain {@code AppendAHandler}'s method and <b>not</b> {@code AppendBHandler}'s —
 * the per-class ordered match selects by annotation presence, not by the whole loaded set.
 * <p>
 * Top-level and public for the same self-contained, reflectively-instantiable reasons as
 * {@link DualMarked}.
 */
@OrderZ
public class SingleMarked {}

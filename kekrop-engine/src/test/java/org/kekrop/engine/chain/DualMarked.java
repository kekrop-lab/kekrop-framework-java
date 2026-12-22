package org.kekrop.engine.chain;

/**
 * The multi-match target for the oracle: it carries <b>both</b> {@link OrderZ} and {@link OrderB},
 * so the engine must match it to <b>both</b> {@link AppendAHandler} and {@link AppendBHandler} and run
 * them against one shared context in chain order ({@code OrderZ}'s handler then {@code OrderB}'s).
 * <p>
 * The annotations are listed {@code @OrderB} before {@code @OrderZ} on purpose — the <b>reverse</b> of
 * the chain order — so the oracle also fails if the engine ever derived the order from the class's own
 * annotation declaration order instead of the {@code after()} chain.
 * <p>
 * It is a top-level public class so its compiled {@code .class} is self-contained, carrying the implicit
 * public no-arg constructor as a real opaque method body — that forces the
 * {@code write(KekropClass, byte[] originalBytes)} opaque-copy path and lets the reload oracle
 * instantiate it reflectively.
 */
@OrderB
@OrderZ
public class DualMarked {}

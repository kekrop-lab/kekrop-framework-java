package org.kekrop.engine.relocate;

/**
 * A <b>non-plain</b> handled target for the relocate-body-to-helper fail-fast guard. It
 * is an {@code interface}, which the model represents as a
 * {@code KekropInterface extends KekropClass<KekropPlainMethod>} — so its declared method {@code m()} is a
 * {@code KekropPlainMethod} exactly like a plain class's method, and a member-level dispatch could reach
 * {@link org.kekrop.engine.Context#relocateBodyToHelper(org.kekrop.model.ast.method.plain.KekropPlainMethod, String)}
 * on it.
 * <p>
 * The bytecode write side copies a verbatim opaque body only for a plain class, so relocating on an interface
 * would drop the body at write-back. {@link RelocateNonPlainHandler} asks for exactly that relocation to
 * prove the engine now <b>rejects it fail-fast</b> (a clear {@code EngineException}) instead of hitting a
 * raw {@code ClassCastException} on the builder cast — the previously latent-only path is now covered.
 */
@RelocateFeature
public interface RelocateInterfaceTarget {

    /** A declared method carried through read as a {@code KekropPlainMethod} — the handler's relocation target. */
    int m();
}

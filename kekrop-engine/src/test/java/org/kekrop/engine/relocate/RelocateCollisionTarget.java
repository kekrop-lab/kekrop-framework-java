package org.kekrop.engine.relocate;

/**
 * The handled target for the collision-guard test: it declares BOTH {@code m()} and
 * {@code m$original()} up front, each with the identical {@code ()I} descriptor. When
 * {@link RelocateCollisionHandler} tries to relocate {@code m}'s body into the helper name
 * {@code m$original}, that name + descriptor is already taken — so the operation must fail fast with a
 * clear diagnostic rather than silently overwrite or shadow the pre-existing method.
 * <p>
 * Both bodies are real (opaque) so the class carries genuine method members; the collision is on the
 * {@code name + descriptor} key the engine derives, not on anything about the bodies.
 */
@RelocateFeature
public class RelocateCollisionTarget {

    public int m() {
        return 1;
    }

    public int m$original() {
        return 2;
    }
}

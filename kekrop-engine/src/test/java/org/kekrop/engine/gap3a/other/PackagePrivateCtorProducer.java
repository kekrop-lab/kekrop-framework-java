package org.kekrop.engine.gap3a.other;

/**
 * A fixture <b>class</b> supertype {@code T} that is {@code public} (so it can be named as a
 * supertype from another package) yet exposes <b>only a package-private (default-access) no-arg
 * constructor</b>. It deliberately lives in a <b>different package</b> than the outer classes the desugar
 * fixtures create ({@code org.kekrop.engine.gap3a}), so that a synthetic {@code super()} emitted into a
 * satellite in the outer's package could not legally reach this constructor.
 * <p>
 * This pins finding NEW-1: a cross-package package-private no-arg constructor must be rejected up front by
 * {@code AnonymousClassDesugar.verifyAccessibleNoArgConstructor} with a located {@code EngineException},
 * rather than being accepted (as "not private") only to throw {@code IllegalAccessError} at load time.
 */
public abstract class PackagePrivateCtorProducer {

    /** Package-private (default-access) no-arg constructor — unreachable by a satellite in another package. */
    PackagePrivateCtorProducer() {
        // Intentionally package-private: reachable only from within org.kekrop.engine.gap3a.other.
    }

    /** Produces the constant the hoisted anonymous body was modeled to return. */
    public abstract int produce();
}

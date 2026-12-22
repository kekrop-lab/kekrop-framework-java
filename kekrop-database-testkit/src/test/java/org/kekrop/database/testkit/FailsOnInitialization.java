package org.kekrop.database.testkit;

/**
 * A class whose static initialization always fails. Loading it is harmless; initializing it throws an
 * {@link ExceptionInInitializerError}, which is itself a {@link LinkageError}. That makes it the probe for
 * "loaded without being initialized": a class probe that initialized it would see the error and report
 * the class absent, one that only loads it reports it present.
 *
 * <p>Only ever referenced <b>by name</b>, from {@code TestkitWithoutTestcontainersTest}.
 */
final class FailsOnInitialization {

    @SuppressWarnings("unused") // its initializer is the point
    static final int NEVER_READ = failToInitialize();

    private FailsOnInitialization() {}

    /** Always throws: a plain throwing initializer expression, since a static block that cannot complete does not compile. */
    private static int failToInitialize() {
        throw new IllegalStateException("static initialization fails on purpose");
    }
}

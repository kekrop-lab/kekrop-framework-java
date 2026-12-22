package org.kekrop.scheduler;

/**
 * Test-only stand-in for {@code kekrop-scheduler}'s real {@code KekropJobRegistrar} SPI, at the exact
 * qualified name {@code RegistrarServiceFileWriterTest} scans for.
 * <p>
 * {@code kekrop-maven-plugin} deliberately has NO dependency (main or test) on {@code kekrop-scheduler}:
 * the writer matches an SPI by its qualified name as a plain {@link String}, read off each candidate's
 * {@code .class} bytes via the Class-File API. This interface only gives the fixtures under {@code
 * org.kekrop.maven.fixture} something real to {@code implements}; the real method signature is
 * irrelevant because the method is never invoked.
 */
public interface KekropJobRegistrar {

    // EmptyMethod (same per-site precedent as the other registrar stubs): implementations are
    // fixtures
    // found by a class-file scan, never executed.
    @SuppressWarnings("EmptyMethod")
    void register();
}

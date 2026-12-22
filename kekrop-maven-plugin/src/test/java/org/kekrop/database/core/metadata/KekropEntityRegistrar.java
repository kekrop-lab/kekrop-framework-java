package org.kekrop.database.core.metadata;

/**
 * Test-only stand-in for {@code kekrop-database-core}'s real {@code KekropEntityRegistrar} SPI, at the
 * exact qualified name {@code RegistrarServiceFileWriterTest} scans for. (Not linkable even fully
 * qualified: that class is package-private in {@code org.kekrop.maven}, inaccessible from this
 * package.)
 * <p>
 * {@code kekrop-maven-plugin} deliberately has NO dependency (main or test) on {@code
 * kekrop-database-core} — {@code RegistrarServiceFileWriter} matches the SPI by its qualified name as a
 * plain {@link String} constant, read structurally off each candidate's own {@code .class} bytes via
 * the Class-File API, never through a compile-time type reference (see that class's own Javadoc). This interface exists
 * only so the test fixtures under {@code org.kekrop.maven.fixture} have something real to {@code
 * implements}, producing genuine, class-file-readable {@code .class} bytes at this exact binary name —
 * mirroring {@code kekrop-database-handler}'s own precedent of a hand-written stand-in at a fixed
 * qualified name for a type it does not depend on.
 */
public interface KekropEntityRegistrar {

    // EmptyMethod: every implementation is a fixture class
    // whose body is empty by design -- the fixture exists to be found by a class-file scan for this
    // interface, never to be executed.
    @SuppressWarnings("EmptyMethod")
    void registerAll();
}

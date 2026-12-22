package org.kekrop.web.core.server;

/**
 * Test-only stand-in for {@code kekrop-web-core}'s real {@code KekropSocketRouteRegistrar} SPI, at the
 * exact qualified name {@code RegistrarServiceFileWriterTest} scans for. (Not linkable even fully
 * qualified: that class is package-private in {@code org.kekrop.maven}, inaccessible from this
 * package.)
 * <p>
 * {@code kekrop-maven-plugin} deliberately has NO dependency (main or test) on {@code kekrop-web-core}
 * — {@code RegistrarServiceFileWriter} matches an SPI by its qualified name as a plain {@link String}
 * constant, read structurally off each candidate's own {@code .class} bytes via the Class-File API, never through a
 * compile-time type reference (see that class's own Javadoc). This interface exists only so the test
 * fixtures under {@code org.kekrop.maven.fixture} have something real to {@code implements}, producing
 * genuine, class-file-readable {@code .class} bytes at this exact binary name — mirroring the {@code
 * KekropWebRouteRegistrar} test stub's own precedent ,
 * simplified to a parameterless method: the real interface's own {@code
 * register(SocketAddressTable.Builder)} signature is irrelevant here, since this writer never invokes
 * the method — only its declared interfaces are read.
 */
public interface KekropSocketRouteRegistrar {

    // EmptyMethod (same per-site precedent as KekropEntityRegistrar's/KekropWebRouteRegistrar's own
    // stubs): every implementation is a fixture class whose body is empty by design -- the fixture
    // exists to be found by a class-file scan for this interface, never to be executed.
    @SuppressWarnings("EmptyMethod")
    void register();
}

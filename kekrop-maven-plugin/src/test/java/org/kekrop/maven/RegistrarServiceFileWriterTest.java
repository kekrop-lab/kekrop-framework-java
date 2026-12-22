package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.EngineLog;
import org.kekrop.maven.fixture.AlphaKekropJobRegistrar;
import org.kekrop.maven.fixture.AlphaKekropRegistrar;
import org.kekrop.maven.fixture.AlphaKekropSocketRouteRegistrar;
import org.kekrop.maven.fixture.AlphaKekropWebRouteRegistrar;
import org.kekrop.maven.fixture.BetaKekropRegistrar;
import org.kekrop.maven.fixture.NotARegistrar;
import org.kekrop.maven.fixture.ZetaKekropRegistrar;

/**
 * Unit oracle for {@link RegistrarServiceFileWriter}
 * — the Maven-agnostic seam that scans a module's
 * compiled output for implementations of one or more {@code ServiceLoader}-discovered SPIs and
 * (re)writes each interface's own {@code META-INF/services} resource.
 * <p>
 * Every scenario works over a real, test-compiled {@code .class} file copied into a {@code @TempDir}
 * "output directory" — mirroring {@code HandlerDescriptorScannerTest}/{@code PristineStoreTest}'s own
 * "test the Maven-agnostic core with real files" style, and (since this class genuinely needs to parse
 * valid bytecode via the Class-File API, unlike {@code PristineStore}'s fabricated-bytes fixtures) {@code
 * kekrop-database-handler}'s precedent of a hand-written stand-in at a fixed qualified name for each SPI:
 * {@link org.kekrop.database.core.metadata.KekropEntityRegistrar}, {@link
 * org.kekrop.web.core.server.KekropWebRouteRegistrar} and {@link
 * org.kekrop.web.core.server.KekropSocketRouteRegistrar} are TEST-ONLY interfaces
 * local to this module (never a real dependency on {@code kekrop-database-core}/{@code kekrop-web-core}
 * — see each stub's own Javadoc), and {@code org.kekrop.maven.fixture.*} are ordinary classes compiled
 * against one or the other.
 */
class RegistrarServiceFileWriterTest {

    private static final RegistrarServiceFileWriter.Spi ENTITY_REGISTRAR_SPI =
            new RegistrarServiceFileWriter.Spi(
                    "org/kekrop/database/core/metadata/KekropEntityRegistrar",
                    "org.kekrop.database.core.metadata.KekropEntityRegistrar");

    private static final RegistrarServiceFileWriter.Spi WEB_ROUTE_REGISTRAR_SPI =
            new RegistrarServiceFileWriter.Spi(
                    "org/kekrop/web/core/server/KekropWebRouteRegistrar",
                    "org.kekrop.web.core.server.KekropWebRouteRegistrar");

    private static final RegistrarServiceFileWriter.Spi SOCKET_ROUTE_REGISTRAR_SPI =
            new RegistrarServiceFileWriter.Spi(
                    "org/kekrop/web/core/server/KekropSocketRouteRegistrar",
                    "org.kekrop.web.core.server.KekropSocketRouteRegistrar");

    private static final RegistrarServiceFileWriter.Spi JOB_REGISTRAR_SPI =
            new RegistrarServiceFileWriter.Spi(
                    "org/kekrop/scheduler/KekropJobRegistrar",
                    "org.kekrop.scheduler.KekropJobRegistrar");

    private static final String JOB_SERVICE_FILE_RELATIVE_PATH =
            "META-INF/services/org.kekrop.scheduler.KekropJobRegistrar";

    private static final String ENTITY_SERVICE_FILE_RELATIVE_PATH =
            "META-INF/services/org.kekrop.database.core.metadata.KekropEntityRegistrar";

    private static final String WEB_ROUTE_SERVICE_FILE_RELATIVE_PATH =
            "META-INF/services/org.kekrop.web.core.server.KekropWebRouteRegistrar";

    private static final String SOCKET_ROUTE_SERVICE_FILE_RELATIVE_PATH =
            "META-INF/services/org.kekrop.web.core.server.KekropSocketRouteRegistrar";

    /** Precedent: {@code UnhandledTriggerDiagnosticTest}'s own {@code CapturingLog}. */
    private static final class CapturingLog implements EngineLog {
        @NotNull final List<String> infos = new ArrayList<>();

        @Override
        public void info(@NotNull String message) {
            infos.add(message);
        }

        @Override
        public void warn(@NotNull String message) {
            throw new AssertionError("this writer never warns: " + message);
        }
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-2
    @Test
    void severalRegistrarsAreListedOnePerLineInDeterministicSortedOrder(
            @TempDir Path outputDirectory) throws Exception {
        // Copied in a deliberately NON-alphabetical order, to prove the RESULT is sorted, not
        // merely
        // insertion order preserved.
        copyCompiledClassInto(outputDirectory, ZetaKekropRegistrar.class);
        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);
        copyCompiledClassInto(outputDirectory, BetaKekropRegistrar.class);

        CapturingLog log = new CapturingLog();
        RegistrarServiceFileWriter.write(outputDirectory, log, ENTITY_REGISTRAR_SPI);

        List<String> lines =
                Files.readAllLines(outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH));
        assertThat(lines)
                .containsExactly(
                        AlphaKekropRegistrar.class.getName(),
                        BetaKekropRegistrar.class.getName(),
                        ZetaKekropRegistrar.class.getName());
        assertThat(log.infos)
                .as("the count is logged")
                .anySatisfy(message -> assertThat(message).contains("3"));
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-2
    @Test
    void exactlyOneRegistrarIsListed(@TempDir Path outputDirectory) throws Exception {
        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);

        RegistrarServiceFileWriter.write(outputDirectory, new CapturingLog(), ENTITY_REGISTRAR_SPI);

        List<String> lines =
                Files.readAllLines(outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH));
        assertThat(lines).containsExactly(AlphaKekropRegistrar.class.getName());
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-3, MAVEN-PLUGIN-REGISTRAR-5
    @Test
    void noEntitiesWritesNoFileAndRemovesAStaleOne(@TempDir Path outputDirectory) throws Exception {
        // Simulate a stale service file left by an EARLIER, different run of this same output
        // directory (e.g. the entity that used to live here was since removed from the module).
        Path serviceFile = outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH);
        Files.createDirectories(serviceFile.getParent());
        Files.writeString(serviceFile, "org.some.stale.RemovedEntityKekropRegistrar\n");
        // No @Table entity in this run: only a class that does NOT implement the SPI is present.
        copyCompiledClassInto(outputDirectory, NotARegistrar.class);

        CapturingLog log = new CapturingLog();
        RegistrarServiceFileWriter.write(outputDirectory, log, ENTITY_REGISTRAR_SPI);

        assertThat(Files.exists(serviceFile))
                .as("zero registrars found: the stale file must be removed, never left standing")
                .isFalse();
        assertThat(log.infos).as("the removal is logged too").isNotEmpty();
    }

    // Pins DATABASE-HANDLER-MODEL-3: the companion goes away with the last implementor, and stays
    // while one is left.
    @Test
    void aCompanionResourceIsRemovedWithTheLastImplementorOnly(@TempDir Path outputDirectory)
            throws Exception {
        RegistrarServiceFileWriter.Spi spi =
                new RegistrarServiceFileWriter.Spi(
                        ENTITY_REGISTRAR_SPI.internalName(),
                        ENTITY_REGISTRAR_SPI.qualifiedName(),
                        "META-INF/kekrop/companion.yaml");
        Path companion = outputDirectory.resolve("META-INF/kekrop/companion.yaml");
        Files.createDirectories(companion.getParent());
        Files.writeString(companion, "stale: true\n");

        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);
        RegistrarServiceFileWriter.write(outputDirectory, new CapturingLog(), spi);
        assertThat(companion).as("an implementor is left: the companion stays").exists();

        Files.delete(
                outputDirectory.resolve(
                        AlphaKekropRegistrar.class.getName().replace('.', '/') + ".class"));
        RegistrarServiceFileWriter.write(outputDirectory, new CapturingLog(), spi);
        assertThat(companion)
                .as("no implementor is left: the companion goes with the service file")
                .doesNotExist();
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-4
    @Test
    void aRebuildOfUnchangedSourcesIsByteIdenticalAndNeverAppends(@TempDir Path outputDirectory)
            throws Exception {
        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);
        copyCompiledClassInto(outputDirectory, BetaKekropRegistrar.class);
        Path serviceFile = outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH);

        RegistrarServiceFileWriter.write(outputDirectory, new CapturingLog(), ENTITY_REGISTRAR_SPI);
        byte[] firstRunBytes = Files.readAllBytes(serviceFile);

        // A second "run" over the exact same, unchanged compiled output.
        RegistrarServiceFileWriter.write(outputDirectory, new CapturingLog(), ENTITY_REGISTRAR_SPI);
        byte[] secondRunBytes = Files.readAllBytes(serviceFile);

        assertThat(secondRunBytes)
                .as("a rebuild of unchanged sources must be byte-identical, never appended to")
                .isEqualTo(firstRunBytes);
        assertThat(Files.readAllLines(serviceFile))
                .as("still exactly the two providers - a second write must never duplicate entries")
                .containsExactly(
                        AlphaKekropRegistrar.class.getName(), BetaKekropRegistrar.class.getName());
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-3
    @Test
    void aClassNotImplementingTheSpiIsNotListed(@TempDir Path outputDirectory) throws Exception {
        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);
        copyCompiledClassInto(outputDirectory, NotARegistrar.class);

        RegistrarServiceFileWriter.write(outputDirectory, new CapturingLog(), ENTITY_REGISTRAR_SPI);

        List<String> lines =
                Files.readAllLines(outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH));
        assertThat(lines).containsExactly(AlphaKekropRegistrar.class.getName());
    }

    @Test
    void twoInterfacesFoundInOneScanProduceTwoCorrectFiles(@TempDir Path outputDirectory)
            throws Exception {
        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);
        copyCompiledClassInto(outputDirectory, BetaKekropRegistrar.class);
        copyCompiledClassInto(outputDirectory, AlphaKekropWebRouteRegistrar.class);

        RegistrarServiceFileWriter.write(
                outputDirectory, new CapturingLog(), ENTITY_REGISTRAR_SPI, WEB_ROUTE_REGISTRAR_SPI);

        assertThat(Files.readAllLines(outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH)))
                .as("the entity SPI's own file lists only its own implementors")
                .containsExactly(
                        AlphaKekropRegistrar.class.getName(), BetaKekropRegistrar.class.getName());
        assertThat(
                        Files.readAllLines(
                                outputDirectory.resolve(WEB_ROUTE_SERVICE_FILE_RELATIVE_PATH)))
                .as("the web route SPI's own file lists only its own implementor")
                .containsExactly(AlphaKekropWebRouteRegistrar.class.getName());
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-5
    @Test
    void aModuleMatchingOneInterfaceButNotTheOtherWritesOnlyTheMatchedFile(
            @TempDir Path outputDirectory) throws Exception {
        // This module provides an entity registrar but no web route registrar at all.
        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);
        copyCompiledClassInto(outputDirectory, NotARegistrar.class);

        RegistrarServiceFileWriter.write(
                outputDirectory, new CapturingLog(), ENTITY_REGISTRAR_SPI, WEB_ROUTE_REGISTRAR_SPI);

        assertThat(Files.exists(outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH)))
                .as("the matched SPI's file must be written")
                .isTrue();
        assertThat(Files.exists(outputDirectory.resolve(WEB_ROUTE_SERVICE_FILE_RELATIVE_PATH)))
                .as("the SPI with zero matches must get no file at all")
                .isFalse();
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-4, MAVEN-PLUGIN-REGISTRAR-5
    @Test
    void staleFileDeletionFiresPerInterfaceNotGlobally(@TempDir Path outputDirectory)
            throws Exception {
        // Both SPIs carry a stale file left by an earlier, different run.
        Path entityServiceFile = outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH);
        Path webRouteServiceFile = outputDirectory.resolve(WEB_ROUTE_SERVICE_FILE_RELATIVE_PATH);
        Files.createDirectories(entityServiceFile.getParent());
        Files.writeString(entityServiceFile, "org.some.stale.RemovedEntityKekropRegistrar\n");
        Files.writeString(webRouteServiceFile, "org.some.stale.RemovedWebRouteRegistrar\n");
        // This run regenerates only the entity registrar; the web route SPI has nothing this time.
        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);

        RegistrarServiceFileWriter.write(
                outputDirectory, new CapturingLog(), ENTITY_REGISTRAR_SPI, WEB_ROUTE_REGISTRAR_SPI);

        assertThat(Files.readAllLines(entityServiceFile))
                .as(
                        "the entity SPI's stale content must be OVERWRITTEN with this run's own scan, not deleted")
                .containsExactly(AlphaKekropRegistrar.class.getName());
        assertThat(Files.exists(webRouteServiceFile))
                .as(
                        "the web route SPI's stale file must be REMOVED, since this run found no implementor for it")
                .isFalse();
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-12
    @Test
    void aSocketRouteRegistrarFixtureIsFoundAndListed(@TempDir Path outputDirectory)
            throws Exception {
        copyCompiledClassInto(outputDirectory, AlphaKekropSocketRouteRegistrar.class);

        RegistrarServiceFileWriter.write(
                outputDirectory, new CapturingLog(), SOCKET_ROUTE_REGISTRAR_SPI);

        List<String> lines =
                Files.readAllLines(
                        outputDirectory.resolve(SOCKET_ROUTE_SERVICE_FILE_RELATIVE_PATH));
        assertThat(lines).containsExactly(AlphaKekropSocketRouteRegistrar.class.getName());
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-10
    @Test
    void aJobRegistrarFixtureIsFoundAndListed(@TempDir Path outputDirectory) throws Exception {
        copyCompiledClassInto(outputDirectory, AlphaKekropJobRegistrar.class);

        RegistrarServiceFileWriter.write(outputDirectory, new CapturingLog(), JOB_REGISTRAR_SPI);

        assertThat(Files.readAllLines(outputDirectory.resolve(JOB_SERVICE_FILE_RELATIVE_PATH)))
                .containsExactly(AlphaKekropJobRegistrar.class.getName());
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-10: the production list itself carries the job SPI's exact name.
    @Test
    void theProductionScannedListNamesTheJobRegistrarSpi() {
        assertThat(KekropMojo.SCANNED_SPIS).contains(JOB_REGISTRAR_SPI);
    }

    // Pins MAVEN-PLUGIN-REGISTRAR-12
    @Test
    void aModuleDeclaringAllFourKindsProducesAllFourFilesInOneScan(@TempDir Path outputDirectory)
            throws Exception {
        // The case that actually proves every SCANNED_SPIS entry is wired correctly: three
        // matched SPIs would pass even if the fourth's own match were silently dropped from the
        // pass.
        copyCompiledClassInto(outputDirectory, AlphaKekropRegistrar.class);
        copyCompiledClassInto(outputDirectory, AlphaKekropWebRouteRegistrar.class);
        copyCompiledClassInto(outputDirectory, AlphaKekropSocketRouteRegistrar.class);
        copyCompiledClassInto(outputDirectory, AlphaKekropJobRegistrar.class);

        RegistrarServiceFileWriter.write(
                outputDirectory,
                new CapturingLog(),
                ENTITY_REGISTRAR_SPI,
                WEB_ROUTE_REGISTRAR_SPI,
                SOCKET_ROUTE_REGISTRAR_SPI,
                JOB_REGISTRAR_SPI);

        assertThat(Files.readAllLines(outputDirectory.resolve(ENTITY_SERVICE_FILE_RELATIVE_PATH)))
                .as("the entity SPI's own file lists only its own implementor")
                .containsExactly(AlphaKekropRegistrar.class.getName());
        assertThat(
                        Files.readAllLines(
                                outputDirectory.resolve(WEB_ROUTE_SERVICE_FILE_RELATIVE_PATH)))
                .as("the web route SPI's own file lists only its own implementor")
                .containsExactly(AlphaKekropWebRouteRegistrar.class.getName());
        assertThat(
                        Files.readAllLines(
                                outputDirectory.resolve(SOCKET_ROUTE_SERVICE_FILE_RELATIVE_PATH)))
                .as("the socket route SPI's own file lists only its own implementor")
                .containsExactly(AlphaKekropSocketRouteRegistrar.class.getName());
        assertThat(Files.readAllLines(outputDirectory.resolve(JOB_SERVICE_FILE_RELATIVE_PATH)))
                .as("the job SPI's own file lists only its own implementor")
                .containsExactly(AlphaKekropJobRegistrar.class.getName());
    }

    /**
     * Copies the already-compiled {@code .class} of {@code type} from THIS test's own classpath into
     * {@code outputDirectory}, preserving its package path — the same "simulate what the engine already
     * wrote into classesDir" precedent used throughout {@code kekrop-database-handler}'s own
     * engine-integration suites.
     */
    private static void copyCompiledClassInto(@NotNull Path outputDirectory, @NotNull Class<?> type)
            throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = outputDirectory.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in =
                RegistrarServiceFileWriterTest.class
                        .getClassLoader()
                        .getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }
}

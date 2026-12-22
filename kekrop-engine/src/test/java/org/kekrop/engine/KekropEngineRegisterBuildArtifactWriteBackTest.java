package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.buildartifact.BuildArtifactRegisteringHandler;
import org.kekrop.engine.e4.EditedAlpha;

/**
 * The <b>end-to-end write-back</b> execution oracle: a handler that,
 * during a live {@link KekropEngine#run(EngineInput)}, registers a build-time-only artifact through the
 * public {@link Context#registerBuildArtifact(String, byte[])} surface must cause that artifact to
 * actually be materialized on disk — OUTSIDE {@code classesDir}, under its {@code kekrop} sibling
 * directory — proving the new {@code KekropEngine.writeBuildArtifacts} step is genuinely wired into
 * {@code run()}, not merely exercised at the {@link ClassWorld} unit level
 * ({@link ClassWorldRegisterBuildArtifactTest}).
 * <p>
 * Mirrors {@link KekropEngineRegisterResourceWriteBackTest}'s shape, with {@code classesDir} nested one
 * level under its own dedicated {@code @TempDir} root — so the {@code kekrop} SIBLING directory this
 * capability writes into lands inside THIS test's own isolated temp root, never in the JVM's shared temp
 * parent (avoiding any cross-test collision on that shared, unqualified sibling name — see
 * {@code ClassWorld#registerBuildArtifact}'s own javadoc for why no per-{@code classesDir} tag is applied
 * to the artifact path itself, unlike {@link GeneratedOutputManifest}'s own manifest file).
 */
@DisplayName("a handler registering a build artifact through run() writes it outside classesDir")
class KekropEngineRegisterBuildArtifactWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-ARTIFACT-2.
    @Test
    @DisplayName(
            "registerBuildArtifact during run() materializes the file under classesDir's kekrop sibling, never inside classesDir; the trigger class is untouched")
    void registerBuildArtifactDuringRunWritesTheArtifactOutsideClassesDir(
            @TempDir Path root, @TempDir Path serviceDir) throws Exception {
        // Arrange: classesDir nested under its own isolated root (see class javadoc for why), so
        // the
        // "kekrop" sibling this capability writes into cannot collide with any other test's own.
        Path classesDir = root.resolve("classes");
        Files.createDirectories(classesDir);
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        byte[] handledBefore = Files.readAllBytes(handledFile);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, BuildArtifactRegisteringHandler.class.getName());

        // Act: one pass. The handler fires on EditedAlpha and registers a build artifact instead of
        // editing it.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the artifact was materialized under classesDir's OWN sibling "kekrop" directory,
        // carrying the registered content verbatim...
        Path artifactFile =
                classesDir
                        .resolveSibling("kekrop")
                        .resolve(BuildArtifactRegisteringHandler.ARTIFACT_PATH);
        assertThat(Files.exists(artifactFile))
                .as("registered build artifact written at its derived path")
                .isTrue();
        assertThat(Files.readAllBytes(artifactFile))
                .isEqualTo(BuildArtifactRegisteringHandler.CONTENT);
        // ...it never landed INSIDE classesDir (the whole point of this capability)...
        assertThat(Files.exists(classesDir.resolve(BuildArtifactRegisteringHandler.ARTIFACT_PATH)))
                .isFalse();
        // ...while the trigger class — only entered, never editClass()'d/createClass()'d — is
        // unchanged.
        assertThat(Files.readAllBytes(handledFile)).isEqualTo(handledBefore);
    }

    // --- Fixture helpers (mirror KekropEngineRegisterResourceWriteBackTest)
    // ---------------------------

    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    @NotNull
    private Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
        return target;
    }

    /**
     * A class loader that serves a single caller-supplied URL for one service-registration resource and
     * otherwise delegates (class loading delegates to the parent), so the listed handler resolves against
     * the real test classpath while only the {@code META-INF/services} lookup is overridden.
     */
    private static final class IsolatingServiceClassLoader extends ClassLoader {
        @NotNull private final String serviceResourceName;
        @NotNull private final URL serviceUrl;

        IsolatingServiceClassLoader(
                @NotNull ClassLoader parent,
                @NotNull String serviceResourceName,
                @NotNull URL serviceUrl) {
            super(parent);
            this.serviceResourceName = serviceResourceName;
            this.serviceUrl = serviceUrl;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (serviceResourceName.equals(name)) {
                return Collections.enumeration(Collections.singletonList(serviceUrl));
            }
            return super.getResources(name);
        }
    }
}

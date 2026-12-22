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
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.resource.ResourceRegisteringHandler;

/**
 * The <b>end-to-end write-back</b> execution oracle: a handler that, during a live {@link KekropEngine#run(EngineInput)}, registers a non-class
 * resource through the public {@link Context#registerResource(String, byte[])} surface must cause that
 * resource to actually be materialized on disk, under {@code classesDir}, with the right content — proving
 * the new {@code KekropEngine.writeResources} step is genuinely wired into {@code run()}, not merely
 * exercised at the {@link ClassWorld} unit level ({@link ClassWorldRegisterResourceTest}).
 * <p>
 * Mirrors {@link KekropEngineNewClassWriteBackTest}'s shape: the handler set is isolated through a custom
 * class loader (the {@code IsolatingServiceClassLoader} idiom) so only this scenario's single handler
 * reaches the chain; the trigger class ({@link EditedAlpha}, {@code @FeatureA}) is only entered, never
 * edited — {@link ResourceRegisteringHandler} registers a resource instead of editing the handled class —
 * so it must stay byte-for-byte on disk after the run.
 */
@DisplayName("a handler registering a resource through run() writes it to disk under classesDir")
class KekropEngineRegisterResourceWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-RESOURCE-2.
    @Test
    @DisplayName(
            "registerResource during run() materializes the file at classesDir/path with the registered content; the trigger class is untouched")
    void registerResourceDuringRunWritesTheResourceToDisk(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage only the handled trigger (EditedAlpha, @FeatureA). The resource path does
        // not
        // exist on disk yet, and its containing folder (META-INF/kekrop) is not present under
        // classesDir.
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        byte[] handledBefore = Files.readAllBytes(handledFile);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, ResourceRegisteringHandler.class.getName());

        // Act: one pass. The handler fires on EditedAlpha and registers a resource instead of
        // editing it.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the resource was materialized at
        // classesDir/META-INF/kekrop/generated-resource.txt,
        // carrying the registered content verbatim...
        Path resourceFile = classesDir.resolve(ResourceRegisteringHandler.RESOURCE_PATH);
        assertThat(Files.exists(resourceFile))
                .as("registered resource written at its derived path")
                .isTrue();
        assertThat(Files.readAllBytes(resourceFile)).isEqualTo(ResourceRegisteringHandler.CONTENT);
        // ...while the trigger class — only entered, never editClass()'d/createClass()'d — is
        // unchanged.
        assertThat(Files.readAllBytes(handledFile)).isEqualTo(handledBefore);
    }

    // --- Fixture helpers (mirror KekropEngineNewClassWriteBackTest)
    // -----------------------------------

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

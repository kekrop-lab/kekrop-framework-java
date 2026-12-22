package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e5.EditNeighborHandler;
import org.kekrop.engine.e5.Outer;
import org.kekrop.engine.e5.ReadAndDeclineNeighborsHandler;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The <b>single-level end-to-end</b> execution oracle: a handler that, during a live
 * {@link KekropEngine#run(EngineInput)}, reaches a <b>neighbor</b> through the public {@link Context}
 * surface ({@code editNeighbor}) and edits it, must cause that neighbor's own {@code .class} file to be
 * regenerated and written back as valid, executable bytecode.
 * <p>
 * This closes the integration seam the neighbor surface opens that the existing tests do not cover:
 * {@link ClassWorldNeighborContextTest} pins {@code editNeighbor} at the {@code ClassWorld} unit level
 * (it lands in {@code changedEntries()} with the right {@code source()}) but never invokes {@code run()};
 * {@link KekropEngineRunScopedWorldTest} drives the full {@code run()} + write-back + reload/execute path
 * but its handlers only ever edit the <i>entered</i> class via {@code editClass()}. Here the neighbor
 * ({@code Outer$Inner}) carries no handled annotation, so it is never {@code enter}ed by the folder walk —
 * it enters the run-scoped world <b>lazily, mid-pass, through the on-demand loader</b>
 * ({@code ClassWorld.loadNeighbor}, a different registration path than {@code enter}). The oracle proves
 * that a lazily-registered, neighbor-sourced entry still survives into the post-pass
 * {@link ClassWorld#changedEntries()} walk and round-trips through {@code write(model, originalBytes)} (the
 * opaque-constructor-copy path) to runnable bytecode.
 * <p>
 * The handled class ({@link EditedAlpha}, {@code @FeatureA}) is only entered, never edited — the handler
 * edits <b>only</b> the neighbor — so it must stay byte-for-byte on disk while the neighbor is rewritten.
 * The handler set is isolated through a custom class loader (the {@code IsolatingServiceClassLoader} idiom
 * from {@link KekropEngineRunScopedWorldTest}) so only this scenario's single handler reaches the chain.
 */
@DisplayName(
        "a handler editing a neighbor through run() regenerates the neighbor's .class as executable bytecode")
class KekropEngineNeighborWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-NEIGHBOR-9.
    // Pins FRAMEWORK-TRACKING-5
    @Test
    @DisplayName(
            "editNeighbor during run() writes back the neighbor's own .class; the handled class is untouched")
    void editNeighborDuringRunRegeneratesTheNeighborClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage the handled class (EditedAlpha, @FeatureA) and the neighbor (Outer$Inner,
        // carrying
        // NO handled annotation, so it is reached only via the loader, never entered by the folder
        // walk).
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path neighborFile = copyCompiledClassInto(classesDir, Outer.Inner.class);
        byte[] handledBefore = Files.readAllBytes(handledFile);
        ClassLoader handlers = isolatedHandlers(serviceDir, EditNeighborHandler.class.getName());

        // Act: one pass. The handler fires on EditedAlpha and edits ONLY the neighbor via
        // editNeighbor.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): the NEIGHBOR's .class was regenerated and now carries the added
        // method, while
        // the handled class — only entered, never editClass()'d — is byte-for-byte unchanged on
        // disk.
        assertThat(declaredMethodNames(neighborFile)).contains(EditNeighborHandler.METHOD_NAME);
        assertThat(Files.readAllBytes(handledFile)).isEqualTo(handledBefore);

        // Assert (execution oracle): reload the regenerated neighbor and invoke the added method.
        // Loading
        // runs the class through the JVM verifier; a successful invoke returning the built constant
        // proves
        // the neighbor-sourced entry round-tripped to valid, executable bytecode.
        Object inner =
                freshlyLoad(classesDir, EditNeighborHandler.NEIGHBOR_QNAME)
                        .getDeclaredConstructor()
                        .newInstance();
        Method reached = inner.getClass().getDeclaredMethod(EditNeighborHandler.METHOD_NAME);
        assertThat(reached.invoke(inner)).isEqualTo(EditNeighborHandler.VALUE);
    }

    // Pins ENGINE-NEIGHBOR-9.
    @Test
    @DisplayName(
            "a neighbor merely read, and one whose builder was requested and declined, stay byte-for-byte on disk")
    void readOnlyAndDeclinedNeighborsAreLeftUnchangedOnDisk(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: the handled class plus two neighbors the handler reaches without mutating
        // either.
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path readFile = copyCompiledClassInto(classesDir, Outer.Inner.class);
        Path declinedFile = copyCompiledClassInto(classesDir, Outer.Inner.Deep.class);
        byte[] handledBefore = Files.readAllBytes(handledFile);
        byte[] readBefore = Files.readAllBytes(readFile);
        byte[] declinedBefore = Files.readAllBytes(declinedFile);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, ReadAndDeclineNeighborsHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: nothing was rewritten.
        assertThat(Files.readAllBytes(readFile))
                .as("read-only neighbor untouched")
                .isEqualTo(readBefore);
        assertThat(Files.readAllBytes(declinedFile))
                .as("declined neighbor untouched")
                .isEqualTo(declinedBefore);
        assertThat(Files.readAllBytes(handledFile))
                .as("handled class untouched")
                .isEqualTo(handledBefore);
    }

    // --- Fixture helpers (mirror KekropEngineRunScopedWorldTest)
    // --------------------------------------

    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    @NotNull
    private static List<String> declaredMethodNames(@NotNull Path classFile) throws IOException {
        KekropPlainClass regenerated =
                (KekropPlainClass) new BytecodeMapper().read(Files.readAllBytes(classFile));
        List<String> names = new ArrayList<>();
        for (KekropPlainMethod method : regenerated.getDeclaredMethods()) {
            names.add(method.getName());
        }
        return names;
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

    @NotNull
    private Class<?> freshlyLoad(@NotNull Path classesDir, @NotNull String binaryName)
            throws Exception {
        URL[] urls = {classesDir.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            return Class.forName(binaryName, true, loader);
        }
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

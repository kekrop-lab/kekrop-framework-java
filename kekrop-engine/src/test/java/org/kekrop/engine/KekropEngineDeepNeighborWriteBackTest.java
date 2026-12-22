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
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e5.EditDeepNeighborHandler;
import org.kekrop.engine.e5.Outer;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The <b>deep-nesting</b> end-to-end execution oracle: a handler that, during a live
 * {@link KekropEngine#run(EngineInput)}, reaches a <b>three-level deep</b> neighbor
 * ({@code org.kekrop.engine.e5.Outer$Inner$Deep}) through the public {@link Context} surface
 * ({@code editNeighbor}) and edits it, must cause <b>only that deep neighbor's</b> own {@code .class} file
 * to be regenerated and written back as valid, executable bytecode — leaving its parents, its sibling and
 * the handled class byte-for-byte on disk.
 * <p>
 * This is the recursive case this test exists to pin: a resolved nested class itself carries shallow stubs, so
 * "stitching repeats per level" — but the on-demand loader ({@code ClassWorld.loadNeighbor}) is already
 * <b>flat</b> by full binary name ({@code pkg.Outer$Inner$Deep} &rarr;
 * {@code classesDir/pkg/Outer$Inner$Deep.class}, every {@code $} preserved), so arbitrary depth resolves
 * with no extra recursion code. {@link KekropEngineNeighborWriteBackTest} pins the same write-back path at a
 * single level ({@code Outer$Inner}); here the neighbor is one level deeper and three uninvolved bystanders
 * are present, so the oracle proves the deep edit is surgical: exactly one file changes.
 * <p>
 * The handled class ({@link EditedAlpha}, {@code @FeatureA}) is only entered, never edited — the handler
 * edits <b>only</b> the deep neighbor — so it must stay byte-for-byte on disk while the deep neighbor is
 * rewritten. The handler set is isolated through a custom class loader (the
 * {@code IsolatingServiceClassLoader} idiom) so only this scenario's single handler reaches the chain.
 * <p>
 * The regenerated deep neighbor is gated through the full kekrop bytecode contract: an <b>explicit</b> JDK
 * {@link BytecodeAssertions} verification (the mandatory generated-bytecode gate, {@code AGENTS.md} Part 2
 * §1), a round-trip read back through the {@code kekrop-bytecode} facade ({@link BytecodeMapper#read(byte[])}),
 * and finally a reload + invoke under a {@link URLClassLoader} (the JVM verifier) returning the built
 * constant.
 */
@DisplayName(
        "a handler editing a deep (3-level) neighbor through run() regenerates only that .class as executable bytecode")
class KekropEngineDeepNeighborWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-NEIGHBOR-9.
    @Test
    @DisplayName(
            "editNeighbor on Outer$Inner$Deep writes back only that file; parents, sibling and handled class are untouched")
    void editDeepNeighborDuringRunRegeneratesOnlyTheDeepClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage the handled class (EditedAlpha, @FeatureA), the deep neighbor
        // (Outer$Inner$Deep,
        // carrying NO handled annotation, reached only via the loader), and three bystanders that
        // must stay
        // untouched — the two parents (Outer, Outer$Inner) and the deep neighbor's sibling
        // (Outer$Inner$Sibling).
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path deepFile = copyCompiledClassInto(classesDir, Outer.Inner.Deep.class);
        Path outerFile = copyCompiledClassInto(classesDir, Outer.class);
        Path innerFile = copyCompiledClassInto(classesDir, Outer.Inner.class);
        Path siblingFile = copyCompiledClassInto(classesDir, Outer.Inner.Sibling.class);

        byte[] handledBefore = Files.readAllBytes(handledFile);
        byte[] outerBefore = Files.readAllBytes(outerFile);
        byte[] innerBefore = Files.readAllBytes(innerFile);
        byte[] siblingBefore = Files.readAllBytes(siblingFile);

        ClassLoader handlers =
                isolatedHandlers(serviceDir, EditDeepNeighborHandler.class.getName());

        // Act: one pass. The handler fires on EditedAlpha and edits ONLY the deep neighbor via
        // editNeighbor.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): the DEEP neighbor's .class was regenerated and now carries the added
        // method,
        // while every bystander — the handled class, both parents and the sibling — is
        // byte-for-byte unchanged.
        assertThat(declaredMethodNames(deepFile)).contains(EditDeepNeighborHandler.METHOD_NAME);
        assertThat(Files.readAllBytes(handledFile))
                .as("handled class untouched")
                .isEqualTo(handledBefore);
        assertThat(Files.readAllBytes(outerFile))
                .as("Outer parent untouched")
                .isEqualTo(outerBefore);
        assertThat(Files.readAllBytes(innerFile))
                .as("Outer$Inner parent untouched")
                .isEqualTo(innerBefore);
        assertThat(Files.readAllBytes(siblingFile))
                .as("Outer$Inner$Sibling untouched")
                .isEqualTo(siblingBefore);

        // Assert (verifier): the regenerated deep neighbor passes an EXPLICIT ClassFile.verify
        // check ...
        byte[] regenerated = Files.readAllBytes(deepFile);
        BytecodeAssertions.assertValid(regenerated);

        // ... round-trips back through the kekrop-bytecode facade as the deep neighbor's model ...
        KekropClass<?> reread = new BytecodeMapper().read(regenerated);
        assertThat(reread.getQName()).isEqualTo(EditDeepNeighborHandler.NEIGHBOR_QNAME);

        // ... and reloads + executes under the JVM verifier, the added method returning the built
        // constant.
        Object deep =
                freshlyLoad(classesDir, EditDeepNeighborHandler.NEIGHBOR_QNAME)
                        .getDeclaredConstructor()
                        .newInstance();
        Method reached = deep.getClass().getDeclaredMethod(EditDeepNeighborHandler.METHOD_NAME);
        assertThat(reached.invoke(deep)).isEqualTo(EditDeepNeighborHandler.VALUE);
    }

    // --- Fixture helpers (mirror KekropEngineNeighborWriteBackTest)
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
     * otherwise delegates (class loading delegates to the parent), so the listed handler resolves against the
     * real test classpath while only the {@code META-INF/services} lookup is overridden.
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

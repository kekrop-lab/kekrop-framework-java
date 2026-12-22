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
import org.kekrop.engine.e7.NewClassHandler;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The <b>new-class write-back end-to-end</b> execution oracle: a handler that, during a live
 * {@link KekropEngine#run(EngineInput)}, creates a <b>brand-new</b> class from scratch through the public
 * {@link Context#createClass(String)} surface and builds one method on it, must cause that new class's
 * {@code .class} to be written to disk — under a possibly-new package folder — as valid, executable bytecode.
 * <p>
 * This covers new-class creation, which the {@code Context} contract describes separately:
 * the prior write-back oracles all rewrite an <i>existing</i> class read from bytecode. Here the new class
 * ({@code org.kekrop.engine.e7.Generated}) is never on disk before the run and is reached neither by
 * {@code enter} (the folder walk) nor by the on-demand neighbor loader — it enters the run-scoped world
 * purely through {@code createClass}, is born <b>changed</b> (no {@code editClass()}), carries <b>no</b>
 * original bytes (a from-scratch class has no opaque body), and is written via
 * {@code write(model, null, resolver)} after its package folder is created under {@code classesDir}.
 * <p>
 * The trigger class ({@link EditedAlpha}, {@code @FeatureA}) is only entered, never edited — the handler
 * creates a new class instead of editing the handled one — so it must stay byte-for-byte on disk while the
 * new class is written. The generated method is {@code static} on purpose: a from-scratch class has no
 * constructor, so the execution oracle invokes it without instantiating the class. The handler set is
 * isolated through a custom class loader (the {@code IsolatingServiceClassLoader} idiom) so only this
 * scenario's single handler reaches the chain.
 * <p>
 * <b>API surface.</b> This test (through {@link NewClassHandler}) is written against
 * {@code Context.createClass} and the no-original-bytes write-back path.
 */
@DisplayName(
        "a handler creating a new class through run() writes it to disk as executable bytecode")
class KekropEngineNewClassWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-CREATION-3.
    // Pins FRAMEWORK-TRACKING-4
    @Test
    @DisplayName(
            "createClass during run() writes the new .class at its qName-derived path; the trigger class is untouched")
    void createClassDuringRunWritesTheNewClass(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: stage only the handled trigger (EditedAlpha, @FeatureA). The new class does NOT
        // exist on
        // disk yet, and its package folder (org/kekrop/engine/e7) is not present under classesDir.
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        byte[] handledBefore = Files.readAllBytes(handledFile);
        ClassLoader handlers = isolatedHandlers(serviceDir, NewClassHandler.class.getName());

        // Act: one pass. The handler fires on EditedAlpha and creates a brand-new class via
        // createClass.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): the new .class was written at its qName-derived path, under a freshly
        // created
        // package folder, and carries the generated method...
        Path generatedFile = classesDir.resolve("org/kekrop/engine/e7/Generated.class");
        assertThat(Files.exists(generatedFile))
                .as("new class written at its derived path")
                .isTrue();
        assertThat(declaredMethodNames(generatedFile)).contains(NewClassHandler.METHOD_NAME);
        // ...while the trigger class — only entered, never editClass()'d — is byte-for-byte
        // unchanged.
        assertThat(Files.readAllBytes(handledFile)).isEqualTo(handledBefore);

        // Assert (execution oracle): reload the new class and invoke its static method. Loading
        // runs the
        // class through the JVM verifier; a successful invoke returning the built constant proves
        // the
        // from-scratch, no-original-bytes entry round-tripped to valid, executable bytecode.
        Class<?> generated = freshlyLoad(classesDir, NewClassHandler.GENERATED_QNAME);
        Method method = generated.getDeclaredMethod(NewClassHandler.METHOD_NAME);
        assertThat(method.invoke(null)).isEqualTo(NewClassHandler.VALUE);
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

    /**
     * Loads {@code binaryName} from {@code classesDir} through a fresh loader whose parent is the platform
     * loader, so the newly written class is taken from disk. The new class extends {@code Object} and has no
     * external dependencies, so the platform parent suffices.
     */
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

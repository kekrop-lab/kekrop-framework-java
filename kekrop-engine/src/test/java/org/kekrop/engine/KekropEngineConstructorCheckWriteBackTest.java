package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.ctor.ConstructorCheckExactHandler;
import org.kekrop.engine.ctor.ConstructorCheckExactTarget;
import org.kekrop.engine.ctor.ConstructorCheckMismatchHandler;
import org.kekrop.engine.ctor.ConstructorCheckMismatchTarget;
import org.kekrop.engine.ctor.MapConsumer;

/**
 * The <b>constructor-resolver write-back end-to-end</b> execution oracle: it proves
 * {@link ClasspathConstructorResolver} is actually wired into a live {@link KekropEngine#run(EngineInput)}
 * — the SPI and the emit-time check in {@code kekrop-bytecode} with a deliberately inert
 * default ({@link org.kekrop.bytecode.write.ConstructorResolver#PERMISSIVE}), so a unit test of the resolver in
 * isolation (see {@link ClasspathExternalCallResolverTest}'s sibling coverage of the external-call seam)
 * proves nothing about whether a real build ever exercises it.
 * <p>
 * Reproduces the original defect shape exactly, the way {@code GeneratedBodyNewExpressionConstructorCheckTest}
 * (kekrop-bytecode) pins it against a <b>fake</b> resolver — here against the <b>real</b>,
 * classpath-backed one: {@link MapConsumer} is a genuine compiled fixture whose only constructor declares
 * {@code java.util.Map}. A handler-generated body that hands it a local declared as the narrower
 * {@code java.util.HashMap} must fail the build with a message naming the type and the mismatched
 * descriptor ({@link #mismatchedConstructorFailsTheBuildNamingTypeAndDescriptor}); a body that hands it a
 * local declared as the exact {@code java.util.Map} type must still build and execute
 * ({@link #exactMatchConstructionBuildsAndExecutes}).
 */
@DisplayName(
        "a handler-generated `new` expression is checked against the real constructor at write time")
class KekropEngineConstructorCheckWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-CONSTRUCTOR-13.
    @Test
    @DisplayName(
            "a HashMap-declared local handed to "
                    + "MapConsumer's Map-declaring constructor fails the build naming the type and the descriptor")
    void mismatchedConstructorFailsTheBuildNamingTypeAndDescriptor(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        copyCompiledClassInto(classesDir, ConstructorCheckMismatchTarget.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, ConstructorCheckMismatchHandler.class.getName());

        Throwable thrown =
                catchThrowable(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)));

        assertThat(thrown)
                .as("the run must fail — a mismatched constructor is not silently accepted")
                .isNotNull();
        assertThat(thrown).isInstanceOf(EngineException.class);
        String causeChain = causeChainText(thrown);
        assertThat(causeChain)
                .as("the failure must name the constructed type")
                .contains(MapConsumer.class.getName().replace('.', '/'));
        assertThat(causeChain)
                .as("the failure must name the synthesised (mismatched) descriptor")
                .contains("(Ljava/util/HashMap;)V");
    }

    // Pins ENGINE-CONSTRUCTOR-14.
    @Test
    @DisplayName(
            "a legitimate exact-match construction still builds; the generated method executes and "
                    + "returns a real MapConsumer")
    void exactMatchConstructionBuildsAndExecutes(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        Path targetFile = copyCompiledClassInto(classesDir, ConstructorCheckExactTarget.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, ConstructorCheckExactHandler.class.getName());

        // Act: run() must complete without throwing — the resolver confirms the real constructor
        // exists.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        assertThat(Files.size(targetFile)).as("the class was regenerated").isPositive();

        // Assert (execution oracle): reload and invoke the generated method. Linking against
        // MapConsumer's
        // real (Ljava/util/Map;)V constructor — and the JVM verifier accepting the regenerated
        // bytecode —
        // can only succeed if the check let the exact-match descriptor through unchanged.
        Class<?> reloaded = freshlyLoad(classesDir, ConstructorCheckExactTarget.class.getName());
        Object instance = reloaded.getDeclaredConstructor().newInstance();
        Method generated = reloaded.getDeclaredMethod(ConstructorCheckExactHandler.METHOD_NAME);
        Object result = generated.invoke(instance);

        assertThat(result)
                .as("the generated method must return a real MapConsumer instance")
                .isNotNull();
        assertThat(result.getClass().getName()).isEqualTo(MapConsumer.class.getName());
    }

    // --- Fixture helpers (mirror KekropEngineExternalCallWriteBackTest)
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

    /** Flattens a throwable and its whole cause chain into one string, for robust diagnostic assertions. */
    @NotNull
    private static String causeChainText(@NotNull Throwable thrown) {
        StringBuilder text = new StringBuilder();
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            if (current.getMessage() != null) {
                text.append(current.getMessage()).append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Loads the regenerated {@code binaryName} from {@code classesDir} through a loader whose parent is the
     * test class loader, so {@link MapConsumer} (and {@code java.util.Map}) link against the real test
     * classpath. Only {@code binaryName} itself is taken from disk (so the freshly added method is seen);
     * everything else delegates to the parent — see {@link FreshTargetClassLoader}.
     */
    @NotNull
    private Class<?> freshlyLoad(@NotNull Path classesDir, @NotNull String binaryName)
            throws Exception {
        URL[] urls = {classesDir.toUri().toURL()};
        try (FreshTargetClassLoader loader =
                new FreshTargetClassLoader(urls, getClass().getClassLoader(), binaryName)) {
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

    /**
     * A loader that loads exactly one class — the regenerated target — from its own URLs ({@code classesDir})
     * and delegates everything else to its parent (the test class loader). This loads the rewritten target
     * from disk (so its freshly generated method is visible) while {@link MapConsumer} and {@code java.util.Map}
     * resolve through the parent against the test classpath, with one stable type identity.
     */
    private static final class FreshTargetClassLoader extends URLClassLoader {
        @NotNull private final String targetBinaryName;

        FreshTargetClassLoader(
                @NotNull URL[] urls,
                @NotNull ClassLoader parent,
                @NotNull String targetBinaryName) {
            super(urls, parent);
            this.targetBinaryName = targetBinaryName;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                if (targetBinaryName.equals(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) {
                        // From classesDir (the regenerated bytes), NOT delegated to the parent
                        // which still
                        // holds the original, method-less target on the test classpath.
                        loaded = findClass(name);
                    }
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
            }
            return super.loadClass(name, resolve);
        }
    }
}

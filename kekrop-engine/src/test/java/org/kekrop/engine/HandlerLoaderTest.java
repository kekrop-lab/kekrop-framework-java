package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.ServiceConfigurationError;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Oracle for {@link HandlerLoader}: {@code load(ClassLoader)} discovers {@link Handler}
 * implementations through {@link java.util.ServiceLoader} from the <i>given</i> class loader, and a
 * broken service registration surfaces as an {@link EngineException} that wraps the underlying
 * {@link ServiceConfigurationError}.
 * <p>
 * This is the risky core of handler discovery (the plugin must find handlers in <i>its own</i>
 * dependencies, supplied as an explicit class loader, never the ambient context loader). The happy
 * path uses the real test classpath, where {@link GoodHandler} is registered via
 * {@code src/test/resources/META-INF/services/org.kekrop.engine.Handler}. The negative path uses a
 * synthetic class loader that exposes only a broken registration, so it cannot interfere with the
 * happy path's registration on the shared test classpath.
 * <p>
 * The returned list is "all discovered handlers", not "ordered handlers": ordering is
 * {@code HandlerChain}'s job, so these tests never assert on {@code ServiceLoader} order.
 */
class HandlerLoaderTest {

    /**
     * A sample annotation a handler can own, standing in for a real feature annotation.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface Sample {}

    /**
     * A well-behaved handler registered on the real test classpath (see the {@code META-INF/services}
     * file). {@code public} with a public no-arg constructor so {@code ServiceLoader} can instantiate
     * it from the classpath (unnamed-module) provider mechanism.
     */
    public static final class GoodHandler implements Handler {
        public GoodHandler() {
            // ServiceLoader requires an accessible public no-arg constructor.
        }

        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return Sample.class;
        }

        @Override
        public void handle(@NotNull Context ctx) {
            // No-op: discovery, not execution, is under test here.
        }
    }

    /**
     * A handler whose construction always fails. {@code ServiceLoader} wraps the thrown exception in a
     * {@link ServiceConfigurationError} when it tries to instantiate the provider, which is exactly
     * the failure {@link HandlerLoader#load} must wrap into an {@link EngineException}.
     */
    public static final class BrokenHandler implements Handler {
        public BrokenHandler() {
            throw new IllegalStateException("boom: this handler cannot be constructed");
        }

        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return Sample.class;
        }

        @Override
        public void handle(@NotNull Context ctx) {
            // Unreachable: the constructor always throws.
        }
    }

    /**
     * A class loader that serves a single, caller-supplied URL for one service-registration resource
     * name and otherwise delegates. Class loading itself delegates to the parent (standard
     * delegation), so the listed provider class is resolved against the real test classpath; only the
     * {@code META-INF/services} lookup is overridden. This isolates the negative scenario from the
     * real registration on the shared test classpath.
     */
    private static final class SingleServiceClassLoader extends ClassLoader {
        @NotNull private final String serviceResourceName;
        @NotNull private final URL serviceUrl;

        SingleServiceClassLoader(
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

    // Pins ENGINE-DISCOVERY-1.
    // Pins ENGINE-DISCOVERY-1
    @Test
    void loaderWithNoRegisteredHandlerYieldsAnEmptyList() {
        ClassLoader noRegistrations =
                new ClassLoader(getClass().getClassLoader()) {
                    @Override
                    public Enumeration<URL> getResources(String name) throws IOException {
                        if (name.startsWith("META-INF/services/")) {
                            return Collections.emptyEnumeration();
                        }
                        return super.getResources(name);
                    }
                };

        List<Handler> handlers = HandlerLoader.load(noRegistrations);

        assertThat(handlers).isNotNull().isEmpty();
    }

    // Pins ENGINE-DISCOVERY-1
    @Test
    void discoversHandlerRegisteredOnTheGivenClassLoadersClasspath() {
        List<Handler> handlers = HandlerLoader.load(getClass().getClassLoader());

        assertThat(handlers).isNotNull();
        assertThat(handlers).hasAtLeastOneElementOfType(GoodHandler.class);

        Handler discovered =
                handlers.stream()
                        .filter(GoodHandler.class::isInstance)
                        .findFirst()
                        .orElseThrow(AssertionError::new);
        assertThat(discovered.handles()).isEqualTo(Sample.class);
    }

    // Pins ENGINE-DISCOVERY-1.
    @Test
    void loaderWithNoRegistrationYieldsAnEmptyList(@TempDir Path tempDir) throws IOException {
        Path serviceFile = tempDir.resolve("empty-handler-registration");
        Files.write(serviceFile, List.of());
        ClassLoader emptyLoader =
                new SingleServiceClassLoader(
                        getClass().getClassLoader(),
                        "META-INF/services/" + Handler.class.getName(),
                        serviceFile.toUri().toURL());

        List<Handler> handlers = HandlerLoader.load(emptyLoader);

        assertThat(handlers).isEmpty();
    }

    // Pins ENGINE-DISCOVERY-2.
    // Pins ENGINE-DISCOVERY-2
    @Test
    void brokenProviderSurfacesAsEngineExceptionWrappingServiceConfigurationError(
            @TempDir Path tempDir) throws IOException {
        Path serviceFile = tempDir.resolve("broken-handler-registration");
        Files.write(serviceFile, List.of(BrokenHandler.class.getName()));
        URL serviceUrl = serviceFile.toUri().toURL();
        ClassLoader brokenLoader =
                new SingleServiceClassLoader(
                        getClass().getClassLoader(),
                        "META-INF/services/" + Handler.class.getName(),
                        serviceUrl);

        assertThatThrownBy(() -> HandlerLoader.load(brokenLoader))
                .isInstanceOf(EngineException.class)
                .hasCauseInstanceOf(ServiceConfigurationError.class);
    }

    @Test
    // Intentional null argument: this test verifies the fail-fast guard rejects it.
    // Pins ENGINE-DISCOVERY-3.
    // Pins ENGINE-DISCOVERY-1
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullClassLoaderToGuardTheExplicitLoaderInvariant() {
        // Bucket-A invariant: ServiceLoader.load(service, null) silently falls back to the system
        // class loader, which would discover the WRONG set and defeat the "handlers only from the
        // explicit (plugin) loader, never the ambient/system loader" invariant. The guard must fail
        // fast on null so that regression is impossible to introduce silently.
        assertThatThrownBy(() -> HandlerLoader.load(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("classLoader");
    }

    // Pins ENGINE-DISCOVERY-3.
    @Test
    void handlerLoaderIsANonInstantiableUtilityClass() throws NoSuchMethodException {
        assertThat(Modifier.isFinal(HandlerLoader.class.getModifiers())).isTrue();

        Constructor<HandlerLoader> constructor = HandlerLoader.class.getDeclaredConstructor();

        assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
    }
}

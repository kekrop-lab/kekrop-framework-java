package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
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
 * Oracle for {@link KekropModuleLoader}, mirroring {@code kekrop-engine}'s
 * {@code HandlerLoaderTest}: {@code load(ClassLoader)} discovers {@link KekropModule} implementations
 * through {@link java.util.ServiceLoader} from the <i>given</i> class loader, and a broken service
 * registration surfaces as a {@link KekropLifecycleException} that wraps the underlying
 * {@link ServiceConfigurationError}.
 * <p>
 * The happy path uses the real test classpath, where {@link GoodModule} is registered via
 * {@code src/test/resources/META-INF/services/org.kekrop.lifecycle.KekropModule}. The negative path
 * uses a synthetic class loader that exposes only a broken registration, so it cannot interfere with
 * the happy path's registration on the shared test classpath.
 * <p>
 * The returned list is "all discovered modules", not "ordered modules": ordering is
 * {@link KekropModuleChain}'s job, so these tests never assert on {@code ServiceLoader} order.
 */
class KekropModuleLoaderTest {

    /**
     * A well-behaved module registered on the real test classpath (see the {@code META-INF/services}
     * file). {@code public} with a public no-arg constructor so {@code ServiceLoader} can instantiate
     * it from the classpath (unnamed-module) provider mechanism.
     */
    public static final class GoodModule implements KekropModule {
        public GoodModule() {
            // ServiceLoader requires an accessible public no-arg constructor.
        }

        @NotNull
        @Override
        public String id() {
            return "good-module";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            // No-op: discovery, not initialization, is under test here.
        }
    }

    /**
     * A module whose construction always fails. {@code ServiceLoader} wraps the thrown exception in a
     * {@link ServiceConfigurationError} when it tries to instantiate the provider, which is exactly the
     * failure {@link KekropModuleLoader#load} must wrap into a {@link KekropLifecycleException}.
     */
    public static final class BrokenModule implements KekropModule {
        public BrokenModule() {
            throw new IllegalStateException("boom: this module cannot be constructed");
        }

        @NotNull
        @Override
        public String id() {
            return "broken-module";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            // Unreachable: the constructor always throws.
        }
    }

    /**
     * A class loader that serves a single, caller-supplied URL for one service-registration resource
     * name and otherwise delegates. Class loading itself delegates to the parent (standard delegation),
     * so the listed provider class is resolved against the real test classpath; only the
     * {@code META-INF/services} lookup is overridden. This isolates the negative scenario from the real
     * registration on the shared test classpath.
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

    @Test
    // Pins LIFECYCLE-DISCOVERY-1.
    void discoversModuleRegisteredOnTheGivenClassLoadersClasspath() {
        List<KekropModule> modules = KekropModuleLoader.load(getClass().getClassLoader());

        assertThat(modules).isNotNull();
        assertThat(modules).hasAtLeastOneElementOfType(GoodModule.class);

        KekropModule discovered =
                modules.stream()
                        .filter(GoodModule.class::isInstance)
                        .findFirst()
                        .orElseThrow(AssertionError::new);
        assertThat(discovered.id()).isEqualTo("good-module");
    }

    @Test
    // Pins LIFECYCLE-DISCOVERY-2.
    void brokenProviderSurfacesAsLifecycleExceptionWrappingServiceConfigurationError(
            @TempDir Path tempDir) throws IOException {
        Path serviceFile = tempDir.resolve("broken-module-registration");
        Files.write(serviceFile, List.of(BrokenModule.class.getName()));
        URL serviceUrl = serviceFile.toUri().toURL();
        ClassLoader brokenLoader =
                new SingleServiceClassLoader(
                        getClass().getClassLoader(),
                        "META-INF/services/" + KekropModule.class.getName(),
                        serviceUrl);

        assertThatThrownBy(() -> KekropModuleLoader.load(brokenLoader))
                .isInstanceOf(KekropLifecycleException.class)
                .hasCauseInstanceOf(ServiceConfigurationError.class);
    }

    @Test
    // Intentional null argument: this test verifies the fail-fast guard rejects it.
    @SuppressWarnings("DataFlowIssue")
    // Pins LIFECYCLE-DISCOVERY-3.
    void rejectsNullClassLoaderToGuardTheExplicitLoaderInvariant() {
        // Bucket-A invariant: ServiceLoader.load(service, null) silently falls back to the system
        // class
        // loader, which would discover the WRONG set and defeat the "modules only from the explicit
        // loader, never the ambient/system loader" invariant. The guard must fail fast on null so
        // that
        // this can never happen silently.
        assertThatThrownBy(() -> KekropModuleLoader.load(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("classLoader");
    }

    @Test
    void kekropModuleLoaderIsANonInstantiableUtilityClass() throws NoSuchMethodException {
        assertThat(Modifier.isFinal(KekropModuleLoader.class.getModifiers())).isTrue();

        Constructor<KekropModuleLoader> constructor =
                KekropModuleLoader.class.getDeclaredConstructor();

        assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
    }

    @Test
    void returnsAnEmptyListWhenNoModuleIsRegisteredOnTheGivenClassLoader() throws IOException {
        // Pins LIFECYCLE-DISCOVERY-4: "all discovered modules" may be none, and that is not a
        // failure.
        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            List<KekropModule> modules = KekropModuleLoader.load(empty);

            assertThat(modules).isEmpty();
        }
    }

    @Test
    void reflectiveInstantiationOfTheUtilityClassFailsWithAnAssertionError()
            throws NoSuchMethodException {
        // The private constructor does not merely exist, it throws.
        Constructor<KekropModuleLoader> constructor =
                KekropModuleLoader.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        assertThatThrownBy(constructor::newInstance)
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(AssertionError.class);
    }
}

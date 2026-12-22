package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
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
 * Oracle for {@link ReleaseActionLoader} — the {@link ReleaseAction} sibling
 * of {@code HandlerLoaderTest}, mirroring it verbatim: {@code load(ClassLoader)} discovers
 * {@link ReleaseAction} implementations through {@link java.util.ServiceLoader} from the <i>given</i> class
 * loader, and a broken service registration surfaces as an {@link EngineException} that wraps the
 * underlying {@link ServiceConfigurationError}.
 */
class ReleaseActionLoaderTest {

    /**
     * A well-behaved release action registered on the real test classpath (see the
     * {@code META-INF/services} file). {@code public} with a public no-arg constructor so
     * {@code ServiceLoader} can instantiate it from the classpath (unnamed-module) provider mechanism.
     */
    public static final class GoodReleaseAction implements ReleaseAction {
        public GoodReleaseAction() {
            // ServiceLoader requires an accessible public no-arg constructor.
        }

        @Override
        public void run(@NotNull ReleaseActionContext context) {
            // No-op: discovery, not execution, is under test here.
        }
    }

    /**
     * A release action whose construction always fails — the same {@code ServiceConfigurationError}
     * shape {@code HandlerLoaderTest}'s own {@code BrokenHandler} exercises.
     */
    public static final class BrokenReleaseAction implements ReleaseAction {
        public BrokenReleaseAction() {
            throw new IllegalStateException("boom: this release action cannot be constructed");
        }

        @Override
        public void run(@NotNull ReleaseActionContext context) {
            // Unreachable: the constructor always throws.
        }
    }

    /** Mirrors {@code HandlerLoaderTest}'s own {@code SingleServiceClassLoader}, verbatim in shape. */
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

    // Pins ENGINE-RELEASE-5.
    @Test
    void discoversReleaseActionRegisteredOnTheGivenClassLoadersClasspath() {
        List<ReleaseAction> actions = ReleaseActionLoader.load(getClass().getClassLoader());

        assertThat(actions).isNotNull();
        assertThat(actions).hasAtLeastOneElementOfType(GoodReleaseAction.class);
    }

    // Pins ENGINE-RELEASE-5.
    @Test
    void brokenProviderSurfacesAsEngineExceptionWrappingServiceConfigurationError(
            @TempDir Path tempDir) throws IOException {
        Path serviceFile = tempDir.resolve("broken-release-action-registration");
        Files.write(serviceFile, List.of(BrokenReleaseAction.class.getName()));
        URL serviceUrl = serviceFile.toUri().toURL();
        ClassLoader brokenLoader =
                new SingleServiceClassLoader(
                        getClass().getClassLoader(),
                        "META-INF/services/" + ReleaseAction.class.getName(),
                        serviceUrl);

        assertThatThrownBy(() -> ReleaseActionLoader.load(brokenLoader))
                .isInstanceOf(EngineException.class)
                .hasCauseInstanceOf(ServiceConfigurationError.class);
    }

    @Test
    // Intentional null argument: this test verifies the fail-fast guard rejects it.
    // Pins ENGINE-RELEASE-5.
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullClassLoaderToGuardTheExplicitLoaderInvariant() {
        assertThatThrownBy(() -> ReleaseActionLoader.load(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("classLoader");
    }

    // Pins ENGINE-RELEASE-5.
    @Test
    void releaseActionLoaderIsANonInstantiableUtilityClass() throws NoSuchMethodException {
        assertThat(Modifier.isFinal(ReleaseActionLoader.class.getModifiers())).isTrue();

        Constructor<ReleaseActionLoader> constructor =
                ReleaseActionLoader.class.getDeclaredConstructor();

        assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
    }
}

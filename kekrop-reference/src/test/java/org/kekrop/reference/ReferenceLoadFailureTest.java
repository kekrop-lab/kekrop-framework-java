package org.kekrop.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ServiceConfigurationError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The failing load of {@link References} seen from outside: each test runs a fresh, isolated copy of the
 * classes ({@link IsolatedClasspath}) with an extra {@code META-INF/services} file that adds a clashing or
 * a malformed registration, so no other test in the shared JVM ever sees the broken state.
 */
@DisplayName("References load failures")
class ReferenceLoadFailureTest {

    private static final String KEKROP_REFERENCE_EXCEPTION =
            "org.kekrop.reference.KekropReferenceException";

    @FunctionalInterface
    private interface Call {
        void run() throws Exception;
    }

    private static Path servicesEntry(Path dir, String... lines) throws Exception {
        Path file = dir.resolve("META-INF/services/" + ReferenceRegistration.class.getName());
        Files.createDirectories(file.getParent());
        Files.writeString(file, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        return dir;
    }

    private static Throwable thrownBy(Call call) {
        try {
            call.run();
        } catch (InvocationTargetException e) {
            return e.getCause();
        } catch (Exception e) {
            return e;
        }
        return fail("expected the call to throw");
    }

    // Pins REFERENCE-MODULE-3
    @Test
    @DisplayName("init aborts with KekropReferenceException when a registration clashes")
    void initThrowsOnAClashingRegistration(@TempDir Path dir) throws Exception {
        servicesEntry(dir, ClashFixtures.RegisterClash.class.getName());
        try (IsolatedClasspath isolated = new IsolatedClasspath(dir)) {
            Throwable failure = thrownBy(isolated::initModule);

            assertThat(failure.getClass().getName()).isEqualTo(KEKROP_REFERENCE_EXCEPTION);
            assertThat(failure)
                    .hasMessageContaining("Duplicate key 'user.read'")
                    .hasMessageContaining(ClashFixtures.ClashPermission.class.getName() + ".CLASH")
                    .hasMessageContaining(Fixtures.AuthPermission.class.getName() + ".USER_READ");
        }
    }

    // Pins REFERENCE-MODULE-4
    @Test
    @DisplayName("without the lifecycle loader the same failure occurs at the first access")
    void sameFailureAtFirstAccessWithoutInit(@TempDir Path dir) throws Exception {
        servicesEntry(dir, ClashFixtures.RegisterClash.class.getName());
        try (IsolatedClasspath isolated = new IsolatedClasspath(dir)) {
            Class<?> references = isolated.load(References.class.getName());
            Class<?> permission = isolated.load(Fixtures.Permission.class.getName());
            Method all = references.getMethod("all", Class.class);

            Throwable failure = thrownBy(() -> all.invoke(null, permission));

            assertThat(failure.getClass().getName()).isEqualTo(KEKROP_REFERENCE_EXCEPTION);
            assertThat(failure).hasMessageContaining("Duplicate key 'user.read'");
        }
    }

    // Pins REFERENCE-LOADING-3
    @Test
    @DisplayName(
            "a failing load fails every later get, all and page with its own exception, never a partial collection")
    void failureIsRepeatedOnEveryAccess(@TempDir Path dir) throws Exception {
        servicesEntry(dir, ClashFixtures.RegisterClash.class.getName());
        try (IsolatedClasspath isolated = new IsolatedClasspath(dir)) {
            Class<?> references = isolated.load(References.class.getName());
            Class<?> permission = isolated.load(Fixtures.Permission.class.getName());
            Method get = references.getMethod("get", Class.class, Comparable.class);
            Method all = references.getMethod("all", Class.class);
            Method page = references.getMethod("page", Class.class, int.class, int.class);
            Throwable first = thrownBy(() -> all.invoke(null, permission));

            for (int round = 0; round < 2; round++) {
                assertSameFailure(
                        first, thrownBy(() -> get.invoke(null, permission, "user.write")));
                assertSameFailure(first, thrownBy(() -> all.invoke(null, permission)));
                assertSameFailure(first, thrownBy(() -> page.invoke(null, permission, 0, 10)));
            }
        }
    }

    private static void assertSameFailure(Throwable expected, Throwable actual) {
        assertThat(actual.getClass().getName()).isEqualTo(KEKROP_REFERENCE_EXCEPTION);
        assertThat(actual).hasMessage(expected.getMessage());
    }

    // Pins REFERENCE-FAILURE-8
    @Test
    @DisplayName(
            "a malformed ServiceLoader entry fails the load naming the SPI and carrying the error as cause")
    void malformedServicesEntryIsWrapped(@TempDir Path dir) throws Exception {
        servicesEntry(dir, "org.kekrop.reference.NoSuchRegistration");
        try (IsolatedClasspath isolated = new IsolatedClasspath(dir)) {
            Class<?> references = isolated.load(References.class.getName());
            Class<?> permission = isolated.load(Fixtures.Permission.class.getName());
            Method all = references.getMethod("all", Class.class);

            Throwable failure = thrownBy(() -> all.invoke(null, permission));

            assertThat(failure.getClass().getName()).isEqualTo(KEKROP_REFERENCE_EXCEPTION);
            assertThat(failure.getCause()).isInstanceOf(ServiceConfigurationError.class);
            assertThat(failure.getCause().getMessage())
                    .contains("org.kekrop.reference.NoSuchRegistration");
            assertThat(failure)
                    .hasMessageContaining("org.kekrop.reference.ReferenceRegistration")
                    .hasMessageContaining(failure.getCause().getMessage());
        }
    }

    @Test
    @DisplayName("a null type or key is rejected before the collections are touched")
    void nullArgumentsDoNotTriggerTheLoad() throws Exception {
        try (IsolatedClasspath isolated = new IsolatedClasspath()) {
            Class<?> references = isolated.load(References.class.getName());
            Class<?> permission = isolated.load(Fixtures.Permission.class.getName());
            Method get = references.getMethod("get", Class.class, Comparable.class);
            Method contains = references.getMethod("contains", Class.class, Comparable.class);
            Method all = references.getMethod("all", Class.class);

            assertThat(thrownBy(() -> get.invoke(null, null, "k")))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("type");
            assertThat(thrownBy(() -> get.invoke(null, permission, null)))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("key");
            assertThat(thrownBy(() -> contains.invoke(null, null, "k")))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("type");
            assertThat(thrownBy(() -> contains.invoke(null, permission, null)))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("key");
            assertThat(thrownBy(() -> all.invoke(null, new Object[] {null})))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessage("type");

            assertThat(isolated.countedKeyCalls())
                    .as("no key() ran, so no collection was built")
                    .isZero();
        }
    }
}

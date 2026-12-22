package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;

/**
 * The end-to-end oracle for the per-entity registrar
 * — see {@code TableHandler#generateEntityRegistrar}'s own Javadoc for the full account.
 * Historically, {@code TableHandler.accumulateRegistrarEntry} emitted three {@code EntityRegistry} calls
 * per entity into the shared generated class {@code org.kekrop.database.generated.KekropRegistrar},
 * each naming the entity through a raw {@code Class} literal — the JVM's link-time access check on that
 * literal rejected a package-private entity declared in a foreign package, so {@code registerAll}
 * failed with {@link IllegalAccessError} the first time it actually ran, even though the generation
 * build itself succeeded.
 * <p>
 * <b>Under the per-entity registrar, this defect can no longer occur BY CONSTRUCTION —
 * this test now pins that as a structural guarantee, not a workaround.</b> {@code
 * <Entity>KekropRegistrar} is generated in the ENTITY'S OWN package, same convention as the {@code
 * <Entity>KekropAccess} shell, so its class literal is always same-package with the entity it names —
 * same-package access applies regardless of the entity's own access modifier. This test remains the
 * regression guard for exactly that guarantee, run against a genuinely package-private entity.
 * <p>
 * <b>{@code BytecodeAssertions} alone cannot see this class of defect</b> — a link-time access-level
 * violation is invisible to structural bytecode verification; only actually INVOKING the generated code
 * would surface it (same shape as the cross-package precedents in {@code
 * TableHandlerSnapshotInheritanceEngineIntegrationTest}). {@code BytecodeAssertions} is still run first,
 * per {@code qa/project_patterns.md}, before any reflective load.
 * <p>
 * <b>The fixture is reached by fully-qualified name, never a {@code .class} literal.</b> {@code
 * PackagePrivateTableEntity} (its whole point is being package-private, declared in {@code
 * org.kekrop.database.handler.fixture}) is not accessible from this test's own package ({@code
 * org.kekrop.database.handler}) at compile time — that is a plain Java accessibility rule, unrelated to
 * the JVM link-time class-literal defect under test. Every reference to it below goes through {@link
 * #ENTITY_QNAME}/{@link #REGISTRAR_QNAME} and reflection instead.
 */
@DisplayName(
        "the per-entity registrar reaches a package-private @Table "
                + "entity's Class without an IllegalAccessError")
class TableHandlerPackagePrivateRegistrarEngineIntegrationTest {

    private static final String ENTITY_QNAME =
            "org.kekrop.database.handler.fixture.PackagePrivateTableEntity";
    private static final String REGISTRAR_QNAME =
            "org.kekrop.database.handler.fixture.PackagePrivateTableEntityKekropRegistrar";

    // Pins DATABASE-HANDLER-REGISTRAR-3.
    @Test
    @DisplayName(
            "a package-private @Table entity's own generated <Entity>KekropRegistrar, co-located in "
                    + "the entity's own package: a real engine run's registerAll() must complete "
                    + "without an IllegalAccessError when naming the entity's Class, exactly as it already does "
                    + "for a public entity")
    void registerAllCompletesForAPackagePrivateEntityDeclaredInAForeignPackage(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ENTITY_QNAME);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, ENTITY_QNAME);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class.forName(ENTITY_QNAME, true, loader);
            Class<?> registrarClass = Class.forName(REGISTRAR_QNAME, true, loader);
            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            Method registerAll = registrarClass.getMethod("registerAll");

            assertThatCode(() -> invokeInstance(registerAll, registrar))
                    .as(
                            "registerAll() must complete for a package-private entity declared in the SAME "
                                    + "package as its own generated registrar — never an "
                                    + "IllegalAccessError")
                    .doesNotThrowAnyException();
        }
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

    /**
     * Invokes an instance method reflectively and unwraps {@link InvocationTargetException} so {@code
     * assertThatCode} reports the actual thrown cause (here, the {@link IllegalAccessError} under test),
     * not the reflection wrapper (precedent: {@code TableHandlerMappingGlueEngineIntegrationTest}).
     */
    private static Object invokeInstance(@NotNull Method method, @NotNull Object target)
            throws Throwable {
        try {
            return method.invoke(target);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    /**
     * Copies the already-compiled {@code .class} for {@code qualifiedName} from the test classpath into
     * {@code classesDir}, preserving its package path. Takes the binary name as a plain {@code String}
     * (not a {@code Class<?>} literal) — see the class Javadoc for why.
     */
    @NotNull
    private Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull String qualifiedName)
            throws Exception {
        String resource = qualifiedName.replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + qualifiedName).isNotNull();
            Files.copy(in, target);
        }
        return target;
    }

    /**
     * Reads {@code qualifiedName}'s ENGINE-REWRITTEN {@code .class} bytes off {@code classesDir} and
     * verifies them with {@code BytecodeAssertions} against the JVM specification, asserting an
     * empty report — mandatory before loading generated bytecode via a custom {@code ClassLoader} ({@code
     * qa/project_patterns.md}). Must run AFTER the engine pass, against the file it actually wrote.
     */
    private static void assertJvmValid(@NotNull Path classesDir, @NotNull String qualifiedName)
            throws Exception {
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(qualifiedName.replace('.', '/') + ".class")),
                classesDir);
    }

    /**
     * Builds a {@link URLClassLoader} over {@code classesDir} (the engine's rewritten output) whose
     * parent is the platform loader — no delegation to this test's own classpath, so the entity's
     * ORIGINAL, un-regenerated bytecode is never observed by accident (precedent: {@code
     * TableHandlerMappingGlueEngineIntegrationTest#freshLoaderFor}).
     */
    @NotNull
    private static URLClassLoader freshLoaderFor(@NotNull Path classesDir) throws Exception {
        URL[] urls = {
            classesDir.toUri().toURL(),
            codeSourceUrl(KekropEntity.class),
            codeSourceUrl(EntityAccess.class),
        };
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSourceUrl(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }
}

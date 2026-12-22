package org.kekrop.database.core.metadata;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * The cross-package reset seam for {@link EntityRegistry}'s test-visible {@code reset},
 * auto-registered module-wide via JUnit 5 extension autodetection (this module's own {@code
 * src/test/resources/junit-platform.properties} and {@code META-INF/services/
 * org.junit.jupiter.api.extension.Extension}) — never an opt-in {@code @ExtendWith} on each fixture.
 *
 * <p><b>Why autodetection, not a per-class {@code @ExtendWith}.
 * </b> An opt-in annotation reproduces the same failure shape one layer up: a future test
 * class that registers an entity and forgets the annotation leaks again, and the symptom surfaces —
 * exactly as it did the first time — as an unrelated fixture failing. Autodetection makes the reset
 * unconditional for every test class this module's test JVM ever runs, present or future, so there is
 * no annotation left to forget. The trade this makes — any FUTURE {@code ServiceLoader}-registered JUnit
 * 5 extension on this module's test classpath now attaches automatically too, whether or not that was
 * the intent — is accepted and recorded in this module's {@code junit-platform.properties}, for
 * whoever adds the next one.
 *
 * <p><b>Why this class exists instead of every other package calling {@code EntityRegistry.reset}
 * directly.</b> {@code reset} is deliberately package-private — a test-visible entry point, never a
 * public member a consumer of the shipped library (or this module's own production code, for that
 * matter) could reach by accident. That scoping is correct and stays unchanged. This class
 * sits in the same package as {@link EntityRegistry} for that one reason: to be the one place with
 * package access that autodetection can instantiate and attach everywhere else.
 *
 * <p><b>Class-scoped ({@link AfterAllCallback}), not per-test.</b> Every fixture that registers into
 * {@link EntityRegistry} in this module does so once, in a {@code @BeforeAll}, for every {@code @Test}
 * method in the class to share (registering per test would either duplicate-fail on the second test or
 * force each test to invent its own uniquely-named probe class). Resetting after each test would tear
 * down a registration earlier tests in the same class still need; resetting once, after the whole class
 * has run, is the granularity that actually matches how these fixtures register.
 *
 * <p><b>Harmless for a test class that never registers anything.</b> Autodetection attaches this
 * extension to every test class in the module unconditionally, {@link EntityRegistryTest} (which
 * exercises {@code reset} itself, via its own {@code @AfterEach}) included: {@link
 * EntityRegistry#reset} unconditionally clears three already-{@code ConcurrentHashMap}-backed maps,
 * which is a no-op — not an error, not a side effect visible to anything else — when they are already
 * empty, and {@code EntityRegistryTest} itself never asserts on registry state that survives past a
 * single {@code @Test} method's own {@code @AfterEach}, so the class-level {@code afterAll} this
 * extension additionally runs there finds nothing left to clear.
 *
 * <p><b>Why this lives in {@code src/test}, not {@code src/main}.</b> Even though this class must be
 * {@code public} for {@code ServiceLoader} to instantiate it from another package, that visibility never
 * reaches production code: Maven never puts a module's test classes on its own main compile/runtime
 * classpath, so nothing under {@code src/test} — public or not — ships in the built artifact. The seam a
 * real consumer of this library could ever reach stays exactly {@link EntityRegistry}'s own
 * package-private {@code reset}.
 */
public final class EntityRegistryResetExtension implements AfterAllCallback {

    @Override
    public void afterAll(ExtensionContext context) {
        EntityRegistry.reset();
    }
}

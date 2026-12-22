package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The state <b>most consumers are actually in</b>: Testcontainers is not on the classpath at all (it is optional and
 * not inherited).
 *
 * <p><b>This class is run by its own surefire execution</b>, {@code without-testcontainers} in this
 * module's {@code pom.xml}, with <b>all four</b> {@code org.testcontainers:*} artifacts this module's
 * tree carries excluded from the test classpath — and it is excluded from the ordinary execution, where
 * those artifacts are present and every assertion below would be false. The split is what turns "an
 * absent optional dependency is handled" from a claim about the code's shape into a measurement the build
 * takes on every run.
 *
 * <p>What it measures, beyond the selection rule itself: that <b>nothing eagerly links a Testcontainers
 * type</b>. Constructing the provider, asking it for availability, reading its remedy and building the
 * whole candidate list all happen here with the library gone — a {@code NoClassDefFoundError} anywhere in
 * that path would fail this suite, which is exactly the failure mode a consumer would otherwise discover
 * instead of us.
 */
class TestkitWithoutTestcontainersTest {

    private static final @NotNull String URL_VARIABLE = "MYAPP_IT_JDBC_URL";
    private static final @NotNull String URL = "jdbc:postgresql://localhost:5432/myapp_it";

    /**
     * One class per {@code org.testcontainers:*} artifact this module's dependency tree carries —
     * {@code postgresql} -> {@code jdbc} -> {@code database-commons} -> {@code testcontainers}, every hop
     * compile-scoped, so all four reach the test classpath and all four are excluded by the {@code
     * without-testcontainers} execution. Each entry was verified against the jar it names, not inferred
     * from the package.
     *
     * <p>This map is what gives "the library is gone" its own oracle. Checking only the probed class
     * measures a strictly weaker claim than
     * the one the execution makes, and would leave a half-removed library looking exactly like an absent
     * one — the false negative the whole execution exists to prevent.
     */
    private static final @NotNull Map<String, String> ONE_CLASS_PER_EXCLUDED_ARTIFACT =
            Map.of(
                    TestcontainersDatabaseProvider.PROBE_CLASS,
                    "org.testcontainers:postgresql",
                    "org.testcontainers.containers.JdbcDatabaseContainer",
                    "org.testcontainers:jdbc",
                    "org.testcontainers.ext.ScriptUtils",
                    "org.testcontainers:database-commons",
                    "org.testcontainers.utility.DockerImageName",
                    "org.testcontainers:testcontainers");

    // Pins DATABASE-TESTKIT-CONTAINERS-6
    @Test
    @DisplayName(
            "no org.testcontainers artifact is on this classpath - otherwise nothing below means anything")
    void theClasspathIsGenuinelyWithoutTestcontainers() {
        ONE_CLASS_PER_EXCLUDED_ARTIFACT.forEach((className, artifact) ->
                assertThatThrownBy(() -> Class.forName(className))
                        .as(
                                "%s is still on the test classpath, so %s was not excluded",
                                className, artifact)
                        .isInstanceOf(ClassNotFoundException.class));
    }

    /**
     * The same claim as the test above, asked of the classpath instead of a list.
     *
     * <p>The map above and {@code classpathDependencyExcludes} in this module's {@code pom.xml} are two
     * hand-maintained lists that have to agree, and the pom's own comment says "the guard is what will
     * notice if only one of the two is done". That holds in exactly one direction — an artifact added to
     * the guard but not to the excludes does fail the test above. It does not hold in the direction that
     * actually happens: an {@code org.testcontainers} module entering the tree transitively, through a
     * version bump of {@code org.testcontainers:postgresql}, is written into neither list by anyone, is
     * not excluded, and is not probed — so this execution would go on running against a classpath
     * carrying a Testcontainers artifact, green, while claiming to measure one that carries none.
     *
     * <p>This check needs no list: it asks the running JVM what is on its classpath and refuses any
     * entry from the group. It is the {@code isTheRealTestClasspath} precondition that keeps it from
     * being the thing it is guarding against — a check that finds nothing because it was looking at
     * nothing.
     *
     * <p>Its mirror lives in {@code KekropDatabaseExtensionModeTest}, in the OTHER execution, and asserts
     * the same reader finds these artifacts when they really are present; a detector that cannot detect
     * would otherwise pass here for the wrong reason.
     */
    // Pins DATABASE-TESTKIT-CONTAINERS-6
    @Test
    @DisplayName(
            "and no jar of the org.testcontainers group at all - the list-free form of the same claim")
    void noArtifactOfTheTestcontainersGroupSurvivesOnTheClasspath() {
        assertThat(ClasspathEntries.isTheRealTestClasspath())
                .as(
                        "java.class.path is not this module's test classpath, so the check below would "
                                + "measure nothing and pass: %s",
                        ClasspathEntries.current())
                .isTrue();

        assertThat(ClasspathEntries.testcontainersArtifacts())
                .as(
                        "an org.testcontainers artifact reached this execution's classpath without being "
                                + "named in classpathDependencyExcludes (pom.xml, execution 'without-testcontainers')")
                .isEmpty();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-3
    @Test
    @DisplayName("the container provider is constructible and simply reports itself unavailable")
    void theContainerProviderIsUnavailableRatherThanBroken() {
        try (TestcontainersDatabaseProvider provider =
                new TestcontainersDatabaseProvider(TestcontainersDatabaseProvider.DEFAULT_IMAGE)) {

            assertThat(provider.isAvailable()).isFalse();
            assertThat(provider.remedy()).contains("org.testcontainers:postgresql");
            assertThat(provider.id()).isEqualTo(TestcontainersDatabaseProvider.ID);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-3
    @Test
    @DisplayName("closing a provider that never acquired anything touches no Testcontainers class")
    void closingAnUnacquiredProviderIsSafe() {
        new TestcontainersDatabaseProvider(TestcontainersDatabaseProvider.DEFAULT_IMAGE).close();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-3
    @Test
    @DisplayName(
            "mode 1 still serves: a named database is unaffected by the missing optional dependency")
    void theNamedDatabaseStillServes() {
        try (TestDatabaseProvider selected =
                fixture(Map.of(URL_VARIABLE, URL)).newSelector().select()) {
            assertThat(selected.id()).isEqualTo(EnvironmentDatabaseProvider.ID);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-3
    // Pins DATABASE-TESTKIT-MODES-3
    @Test
    @DisplayName(
            "nothing named and nothing to start: the failure names both remedies, and never skips")
    // Not wrapped in try-with-resources: select() always throws here (no candidate is available in
    // this
    // suite), so no provider is ever returned to close - and a resource variable never referenced
    // in its
    // own try body is itself a compiler warning (-Xlint:try) under this project's -Werror gate. The
    // suppression is
    // deliberately a point suppression at the site.
    @SuppressWarnings("resource") // select() always throws before returning an object
    void nothingAvailableNamesBothRemedies() {
        assertThatThrownBy(() -> fixture(Map.of()).newSelector().select())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining(URL_VARIABLE)
                .hasMessageContaining("org.testcontainers:postgresql")
                .hasMessageContaining(TestcontainersDatabaseProvider.DEFAULT_IMAGE)
                .hasMessageContaining("tried in the order listed")
                .hasMessageContaining("never skips a test");
    }

    // Pins DATABASE-TESTKIT-MODES-6
    @Test
    @DisplayName("the automatic rule adds no mode note - there is no pin to explain")
    // Not wrapped in try-with-resources: see nothingAvailableNamesBothRemedies's own comment. The
    // suppression is
    // deliberately a point suppression at the site.
    @SuppressWarnings("resource") // select() always throws before returning an object
    void theAutomaticRuleAddsNoModeNote() {
        assertThatThrownBy(() -> fixture(Map.of()).newSelector().select())
                .hasMessageNotContaining("Only this mode was tried");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-3
    // Pins DATABASE-TESTKIT-MODES-6
    @Test
    @DisplayName("pinning TESTCONTAINERS here fails with its own remedy, not with a linkage error")
    // Not wrapped in try-with-resources: see nothingAvailableNamesBothRemedies's own comment. The
    // suppression is
    // deliberately a point suppression at the site.
    @SuppressWarnings("resource") // select() always throws before returning an object
    void pinningTheMissingModeFailsWithItsRemedy() {
        KekropDatabaseExtension pinned =
                KekropDatabaseExtension.builder().mode(TestDatabaseMode.TESTCONTAINERS).build();

        assertThatThrownBy(() -> pinned.newSelector().select())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("org.testcontainers:postgresql")
                .hasMessageContaining("mode(TestDatabaseMode.TESTCONTAINERS)");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-1
    @Test
    @DisplayName(
            "the real probe counts a half-present Testcontainers, a class that cannot link, as absent")
    void theRealProbeTreatsALinkageErrorLikeAClassNotFound() throws Exception {
        String halfPresent =
                TestkitWithoutTestcontainersTest.class.getPackageName()
                        + ".HalfPresentTestcontainersClass";

        assertThatThrownBy(() -> Class.forName(halfPresent, false, getClass().getClassLoader()))
                .as(
                        "precondition: loading it must fail with a LinkageError, otherwise this proves nothing")
                .isInstanceOf(LinkageError.class);

        assertThat(realProbe(halfPresent)).isFalse();
        assertThat(realProbe("org.kekrop.database.testkit.NoSuchClassAnywhere")).isFalse();
        assertThat(realProbe(String.class.getName())).isTrue();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-1
    @Test
    @DisplayName("the real probe loads the class without initializing it")
    void theRealProbeLoadsWithoutInitializing() throws Exception {
        String failsOnInitialization = FailsOnInitialization.class.getName();

        assertThatThrownBy(() ->
                        Class.forName(failsOnInitialization, true, getClass().getClassLoader()))
                .as("precondition: initializing it must fail with a LinkageError")
                .isInstanceOf(LinkageError.class);

        assertThat(realProbe(failsOnInitialization))
                .as(
                        "a probe that initialized the class would have seen that error and reported it absent")
                .isTrue();
    }

    /** The provider's real (non-injected) classpath probe, which is a private static method. */
    private static boolean realProbe(@NotNull String className)
            throws ReflectiveOperationException {
        Method probe =
                TestcontainersDatabaseProvider.class.getDeclaredMethod(
                        "isOnClasspath", String.class);
        probe.setAccessible(true);
        return (boolean) probe.invoke(null, className);
    }

    private static @NotNull KekropDatabaseExtension fixture(
            @NotNull Map<String, String> environment) {
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable(URL_VARIABLE)
                .environment(environment::get)
                .build();
    }
}

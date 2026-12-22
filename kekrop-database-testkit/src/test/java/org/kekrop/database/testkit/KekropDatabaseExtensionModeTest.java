package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The selection rule of {@link TestDatabaseProviderSelector} as the fixture actually assembles it, plus the manual
 * override
 * ({@link TestDatabaseMode}) — the candidate list, its order, and what a pinned mode does to both.
 *
 * <p><b>This suite runs with Testcontainers ON the test classpath</b>, which is what makes "an explicitly
 * named database wins over an available container" a real assertion rather than a vacuous one: the
 * container candidate genuinely answers {@code true} here, through the real classpath probe, and is still
 * passed over. The mirror case — Testcontainers genuinely absent — is {@code
 * TestkitWithoutTestcontainersTest}, run by this module's second surefire execution with the artifacts
 * stripped off the classpath.
 *
 * <p>No Docker daemon is involved anywhere: {@code select} deliberately does not acquire, so the
 * container candidate can be chosen, inspected and never started.
 */
class KekropDatabaseExtensionModeTest {

    private static final @NotNull String URL_VARIABLE = "MYAPP_IT_JDBC_URL";
    private static final @NotNull String URL = "jdbc:postgresql://localhost:5432/myapp_it";

    /**
     * The mirror of {@code TestkitWithoutTestcontainersTest}'s list-free classpath check,
     * run in the execution where Testcontainers IS present.
     *
     * <p>That check passes when it finds no artifact of the group. This one proves the same reader finds
     * them when they are there — without it, a reader that silently stopped working (a surefire upgrade
     * handing the forked JVM a manifest-only booter jar, say) would turn the other execution's check
     * green for precisely the reason it exists to rule out. The pair is the falsification; neither half
     * is evidence alone.
     */
    // Pins DATABASE-TESTKIT-CONTAINERS-6
    @Test
    @DisplayName(
            "the classpath reader really does see org.testcontainers artifacts when they are present")
    void theClasspathReaderSeesTestcontainersWhenItIsPresent() {
        assertThat(ClasspathEntries.isTheRealTestClasspath()).isTrue();

        assertThat(ClasspathEntries.testcontainersArtifacts())
                .as(
                        "this execution keeps Testcontainers on the classpath, so the reader must find it")
                .isNotEmpty();
    }

    // Pins DATABASE-TESTKIT-MODES-1
    // Pins DATABASE-TESTKIT-MODES-5
    @Test
    @DisplayName("automatic mode offers both providers, the named database first")
    void automaticOffersBothInDecisionOrder() {
        assertThat(ids(builder(Map.of()).build().candidates()))
                .containsExactly(EnvironmentDatabaseProvider.ID, TestcontainersDatabaseProvider.ID);
    }

    // Pins DATABASE-TESTKIT-MODES-1
    @Test
    @DisplayName("an explicitly named database wins over an available container")
    void namedDatabaseWinsOverAnAvailableContainer() {
        KekropDatabaseExtension fixture = builder(Map.of(URL_VARIABLE, URL)).build();

        assertThat(fixture.candidates().get(1).isAvailable())
                .as(
                        "this suite runs with Testcontainers present, so mode 2 really is a live candidate")
                .isTrue();
        try (TestDatabaseProvider selected = fixture.newSelector().select()) {
            assertThat(selected.id()).isEqualTo(EnvironmentDatabaseProvider.ID);
        }
    }

    // Pins DATABASE-TESTKIT-MODES-1
    @Test
    @DisplayName("with no database named, the container mode gets its turn")
    void withNothingNamedTheContainerModeServes() {
        try (TestDatabaseProvider selected = builder(Map.of()).build().newSelector().select()) {
            assertThat(selected.id()).isEqualTo(TestcontainersDatabaseProvider.ID);
        }
    }

    // Pins DATABASE-TESTKIT-MODES-5
    @Test
    @DisplayName("mode(ENVIRONMENT) drops the container candidate even though it is available")
    void pinningTheEnvironmentDropsTheContainer() {
        KekropDatabaseExtension fixture =
                builder(Map.of()).mode(TestDatabaseMode.ENVIRONMENT).build();

        assertThat(ids(fixture.candidates())).containsExactly(EnvironmentDatabaseProvider.ID);
    }

    // Pins DATABASE-TESTKIT-MODES-5
    @Test
    @DisplayName("mode(TESTCONTAINERS) drops the named-database candidate even though it is set")
    void pinningTestcontainersDropsTheEnvironment() {
        KekropDatabaseExtension fixture =
                builder(Map.of(URL_VARIABLE, URL)).mode(TestDatabaseMode.TESTCONTAINERS).build();

        assertThat(ids(fixture.candidates())).containsExactly(TestcontainersDatabaseProvider.ID);
        try (TestDatabaseProvider selected = fixture.newSelector().select()) {
            assertThat(selected.id()).isEqualTo(TestcontainersDatabaseProvider.ID);
        }
    }

    // Pins DATABASE-TESTKIT-MODES-6
    @Test
    @DisplayName(
            "a pinned mode that cannot serve says it was pinned, instead of silently omitting the other")
    // Not wrapped in try-with-resources: select() always throws here (the only candidate is
    // unavailable), so no provider is ever returned to close - and a resource variable never
    // referenced
    // in its own try body is itself a compiler warning (-Xlint:try) under this project's -Werror
    // gate.
    // The suppression is deliberately a point suppression at the site.
    @SuppressWarnings("resource") // select() always throws before returning an object
    void aPinnedModeNamesItselfInTheFailure() {
        KekropDatabaseExtension fixture =
                builder(Map.of()).mode(TestDatabaseMode.ENVIRONMENT).build();

        assertThatThrownBy(() -> fixture.newSelector().select())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining(URL_VARIABLE)
                .hasMessageContaining("Only this mode was tried")
                .hasMessageContaining(
                        "Only this mode was tried: the fixture pinned it with "
                                + "mode(TestDatabaseMode.ENVIRONMENT). Drop that call to let the testkit choose "
                                + "automatically (an explicitly named database first, a Testcontainers-started "
                                + "one second).")
                .as("the dropped mode contributes no remedy line - it was not a candidate")
                .hasMessageNotContaining("org.testcontainers:postgresql");
    }

    // Pins DATABASE-TESTKIT-BUILDER-1
    @Test
    @DisplayName("a fixture pinned to TESTCONTAINERS needs no environment variable name")
    void pinnedToTestcontainersNeedsNoVariable() {
        KekropDatabaseExtension fixture =
                KekropDatabaseExtension.builder().mode(TestDatabaseMode.TESTCONTAINERS).build();

        assertThat(ids(fixture.candidates())).containsExactly(TestcontainersDatabaseProvider.ID);
    }

    // Pins DATABASE-TESTKIT-BUILDER-1
    @Test
    @DisplayName(
            "every other mode still requires one, and the failure offers the pin as the alternative")
    void everyOtherModeStillRequiresTheVariable() {
        assertThatThrownBy(() -> KekropDatabaseExtension.builder().build())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("requires jdbcUrlVariable(...)")
                .hasMessageContaining("mode(TestDatabaseMode.TESTCONTAINERS)");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-8
    @Test
    @DisplayName("the container image defaults to the framework's own exact pin")
    void theImageDefaultsToTheFrameworkPin() {
        assertThat(TestcontainersDatabaseProvider.DEFAULT_IMAGE).isEqualTo("postgres:18.4-alpine");

        assertThat(builder(Map.of()).build().candidates().get(1).remedy())
                .contains(TestcontainersDatabaseProvider.DEFAULT_IMAGE);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-10
    @Test
    @DisplayName("containerImage(...) overrides it")
    void theImageCanBeOverridden() {
        assertThat(
                        builder(Map.of())
                                .containerImage("pgvector/pgvector:pg17")
                                .build()
                                .candidates()
                                .get(1)
                                .remedy())
                .contains("pgvector/pgvector:pg17")
                .doesNotContain(TestcontainersDatabaseProvider.DEFAULT_IMAGE);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-11
    @Test
    @DisplayName("a blank containerImage is refused at build(), where the caller wrote it")
    void aBlankImageIsRefusedAtBuild() {
        assertThatThrownBy(() -> builder(Map.of()).containerImage(" ").build())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("containerImage(...) must not be blank");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-11
    @Test
    @DisplayName(
            "an image with neither tag nor digest is refused: docker would resolve it as :latest")
    void anUntaggedImageIsRefusedAtBuild() {
        assertThatThrownBy(() -> builder(Map.of()).containerImage("postgres").build())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("names no tag and no digest")
                .hasMessageContaining(":latest")
                .hasMessageContaining(TestcontainersDatabaseProvider.DEFAULT_IMAGE);
    }

    /**
     * The other side of the same rule: refusing an untagged reference must not turn into this module
     * deciding <i>which</i> image is right, which is a recorded decision it deliberately does not make.
     * The registry-with-port cases are the ones a naive "does it contain a colon" test gets backwards in
     * both directions, so both are pinned here.
     */
    // Pins DATABASE-TESTKIT-CONTAINERS-10
    // Pins DATABASE-TESTKIT-CONTAINERS-12
    // Pins DATABASE-TESTKIT-CONTAINERS-13
    @Test
    @DisplayName(
            "every form that does name a concrete image keeps working, registry ports included")
    void aPinnedImageReferenceIsAccepted() {
        assertThat(pinned("postgres:17-alpine")).isTrue();
        assertThat(pinned("pgvector/pgvector:pg17")).isTrue();
        assertThat(
                        pinned(
                                "postgres@sha256:0000000000000000000000000000000000000000000000000000000000000000"))
                .isTrue();
        assertThat(pinned("localhost:5000/postgres:16")).isTrue();
        assertThat(pinned(TestcontainersDatabaseProvider.DEFAULT_IMAGE)).isTrue();

        assertThat(pinned("postgres")).isFalse();
        assertThat(pinned("localhost:5000/postgres"))
                .as("the colon here is the registry's port, not a tag")
                .isFalse();
        assertThat(pinned("postgres@sha256:"))
                .as("a digest is algorithm:encoded by definition; an empty half names no image")
                .isFalse();
        assertThat(pinned("postgres@:")).as("neither half present is still not a digest").isFalse();
    }

    /**
     * A delimiter with nothing after it is not a pin either.
     *
     * <p>{@code isUnpinnedImage} asks whether the last path segment <i>contains</i> a {@code ':'} or an
     * {@code '@'}, so a reference that opens a tag or a digest and then stops — {@code "postgres:"},
     * {@code "postgres@"} — answers {@code true} and is accepted. Neither names a concrete image, which
     * is the property the method's own Javadoc claims to decide ("whether an image reference names a
     * concrete image — a tag or a digest — rather than leaving docker to resolve it as the floating
     * {@code :latest}"), and which {@code build}'s {@code @throws} repeats.
     *
     * <p><b>Measured against the real library rather than argued</b>, on the pinned Testcontainers this
     * module compiles against:
     * <ul>
     *   <li>{@code DockerImageName.parse("postgres@")} succeeds, and reports {@code getVersionPart} =
     *       {@code "latest"} — the floating resolution this rule exists to refuse, reached through the
     *       gate rather than stopped by it;</li>
     *   <li>{@code DockerImageName.parse("postgres:")} throws a bare
     *       {@code ArrayIndexOutOfBoundsException}.</li>
     * </ul>
     *
     * <p>Neither is silent, and that is worth saying plainly: both eventually fail. But they fail at
     * {@code acquire}, wrapped in the message that names the two <i>usual</i> causes — no Docker daemon,
     * or an image that cannot be pulled — and neither is what happened. Refusing at the site the caller
     * wrote the value is the entire point of the rule; that is what the two accepted forms defeat.
     */
    // Pins DATABASE-TESTKIT-CONTAINERS-13
    @Test
    @DisplayName(
            "a delimiter with nothing after it is not a pin: 'postgres:' and 'postgres@' are refused")
    void anEmptyTagOrDigestIsNotAPin() {
        assertThat(pinned("postgres:"))
                .as("an empty tag names no image; Testcontainers cannot even parse it")
                .isFalse();
        assertThat(pinned("postgres@"))
                .as("an empty digest names no image either - Testcontainers resolves it to :latest")
                .isFalse();
    }

    /**
     * @return whether {@code image} survives {@link KekropDatabaseExtension.Builder#build()} — asserted
     *         through the builder rather than through the rule's own helper, so what is pinned is the
     *         behaviour a consumer meets, not an internal predicate
     */
    private static boolean pinned(@NotNull String image) {
        try {
            builder(Map.of()).containerImage(image).build();
            return true;
        } catch (KekropTestkitException refused) {
            return false;
        }
    }

    private static @NotNull KekropDatabaseExtension.Builder builder(
            @NotNull Map<String, String> environment) {
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable(URL_VARIABLE)
                .environment(environment::get);
    }

    private static @NotNull List<String> ids(@NotNull List<TestDatabaseProvider> candidates) {
        return candidates.stream().map(TestDatabaseProvider::id).toList();
    }
}

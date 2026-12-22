package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The fixture's configuration contract. The extension's own JUnit lifecycle needs a live
 * PostgreSQL and is not exercised here; what is checked here is
 * everything that is decided before a connection is ever attempted.
 */
class KekropDatabaseExtensionBuilderTest {

    private static final String URL_VAR = "MYAPP_IT_JDBC_URL";
    private static final String URL = "jdbc:postgresql://localhost:5432/myapp_it";

    // Pins DATABASE-TESTKIT-BUILDER-1
    @Test
    @DisplayName(
            "no JDBC URL variable named: the builder refuses, because there is no name to assume")
    void jdbcUrlVariableIsRequired() {
        assertThatThrownBy(() -> KekropDatabaseExtension.builder().build())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("jdbcUrlVariable")
                .hasMessageContaining("imposes no environment-variable naming of its own");
    }

    // Pins DATABASE-TESTKIT-BUILDER-2
    @Test
    @DisplayName("a user default with no user variable is a configuration mistake, not a constant")
    void userDefaultRequiresItsVariable() {
        assertThatThrownBy(() ->
                        KekropDatabaseExtension.builder()
                                .jdbcUrlVariable(URL_VAR)
                                .userDefault("myapp_it")
                                .build())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("userDefault")
                .hasMessageContaining("userVariable");
    }

    // Pins DATABASE-TESTKIT-BUILDER-2
    @Test
    @DisplayName("a password default with no password variable is refused the same way")
    void passwordDefaultRequiresItsVariable() {
        assertThatThrownBy(() ->
                        KekropDatabaseExtension.builder()
                                .jdbcUrlVariable(URL_VAR)
                                .passwordDefault("secret")
                                .build())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("passwordDefault")
                .hasMessageContaining("passwordVariable");
    }

    /**
     * The third member of the same family, pinned under <b>every</b> mode rather than
     * only the two above: the URL pair's own "a variable is required" check is mode-dependent, so the
     * unconditional rule must be asserted for each mode.
     *
     * <p><b>What this pins, and why the loop is the assertion.</b> {@code build} applies
     * {@code requireVariableForDefault} unconditionally to the URL, user and password pairs. The URL's own
     * "a variable is required" check is the one check a {@code mode(TESTCONTAINERS)} pin switches off, so
     * it cannot refuse a {@code jdbcUrlDefault(...)} with no {@code jdbcUrlVariable(...)} beside it under
     * that pin; without the unconditional check such a default would be accepted and thrown away, and the
     * fixture would start a container the caller never asked for. The claim worth holding is therefore
     * not "the pinned case is refused" but "no mode is the exception", so the test covers every mode.
     *
     * <p>The rule is documented in three places, which is what makes this Bucket A rather than a
     * preference: {@code build}'s own {@code @throws} ("if a default was supplied for a value whose
     * variable was not — for <b>any</b> of the three pairs, mode pin or not"); {@code README.md} §2 ("a
     * default with no variable beside it is refused at {@code build}"); and
     * {@code DATABASE-TESTKIT-BUILDER-7}, which files it under the first of that section's
     * two refusal rules, "no mode could ever honour it". Dropping the pin never rescues this shape — it
     * only changes which check refuses it — and that is precisely what separates it from the settings the
     * module deliberately tolerates, such as {@code jdbcUrlVariable(...)} alone under the same pin.
     */
    // Pins DATABASE-TESTKIT-BUILDER-2
    @Test
    @DisplayName("a JDBC URL default with no URL variable is refused under every mode, pin or not")
    void jdbcUrlDefaultRequiresItsVariableUnderEveryMode() {
        for (TestDatabaseMode mode : TestDatabaseMode.values()) {
            assertThatThrownBy(() ->
                            KekropDatabaseExtension.builder()
                                    .mode(mode)
                                    .jdbcUrlDefault(URL)
                                    .build())
                    .as(
                            "mode(%s) must not be the one mode that lets a default with no variable through",
                            mode)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageContaining("jdbcUrlDefault")
                    .hasMessageContaining("jdbcUrlVariable");
        }
    }

    // Pins DATABASE-TESTKIT-BUILDER-3
    @Test
    @DisplayName(
            "a password variable without a user variable is refused: the password could only be discarded")
    void passwordVariableRequiresAUserVariable() {
        assertThatThrownBy(() ->
                        KekropDatabaseExtension.builder()
                                .jdbcUrlVariable(URL_VAR)
                                .passwordVariable("MYAPP_IT_DB_PASSWORD")
                                .passwordDefault("secret")
                                .build())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("passwordVariable")
                .hasMessageContaining("userVariable")
                .hasMessageContaining("read and then discarded");
    }

    // Pins DATABASE-TESTKIT-BUILDER-3
    @Test
    @DisplayName(
            "a user variable without a password variable stays legitimate: trust auth needs no password")
    void userVariableWithoutAPasswordVariableIsAccepted() {
        assertThat(
                        KekropDatabaseExtension.builder()
                                .jdbcUrlVariable(URL_VAR)
                                .userVariable("MYAPP_IT_DB_USER")
                                .build())
                .isNotNull();
    }

    // Pins DATABASE-TESTKIT-BUILDER-1
    @Test
    @DisplayName("the URL variable alone is enough to build a fixture")
    void urlVariableAloneIsEnough() {
        assertThat(KekropDatabaseExtension.builder().jdbcUrlVariable(URL_VAR).build()).isNotNull();
    }

    // Pins DATABASE-TESTKIT-FIXTURE-5
    @Test
    @DisplayName(
            "settings() before beforeAll names the static-field remedy rather than returning null")
    void settingsBeforeAcquisitionNamesTheRemedy() {
        KekropDatabaseExtension extension =
                KekropDatabaseExtension.builder()
                        .jdbcUrlVariable(URL_VAR)
                        .jdbcUrlDefault(URL)
                        .build();

        assertThatThrownBy(extension::settings)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("static");
    }

    // Pins DATABASE-TESTKIT-FIXTURE-1
    // Pins DATABASE-TESTKIT-ENVIRONMENT-8
    @Test
    @DisplayName("beforeAll resolves the settings through the configured environment lookup")
    void beforeAllAcquiresThroughTheConfiguredEnvironment() {
        KekropDatabaseExtension extension =
                KekropDatabaseExtension.builder()
                        .jdbcUrlVariable(URL_VAR)
                        .jdbcUrlDefault(URL)
                        .environment(Map.of(URL_VAR, "jdbc:postgresql://db:5432/ci")::get)
                        .build();

        extension.acquireProvider();

        assertThat(extension.settings().jdbcUrl()).isEqualTo("jdbc:postgresql://db:5432/ci");
    }

    // Pins DATABASE-TESTKIT-FIXTURE-1
    @Test
    @DisplayName("afterAll releases the provider, so the next class acquires afresh")
    void afterAllReleasesTheProvider() {
        KekropDatabaseExtension extension =
                KekropDatabaseExtension.builder()
                        .jdbcUrlVariable(URL_VAR)
                        .jdbcUrlDefault(URL)
                        .build();

        extension.acquireProvider();
        extension.releaseProvider();

        assertThatThrownBy(extension::settings).isInstanceOf(KekropTestkitException.class);
    }

    // Pins DATABASE-TESTKIT-FIXTURE-1
    @Test
    @DisplayName(
            "a nested class's afterAll does not release the provider its enclosing class still needs")
    void nestedContainerDoesNotReleaseEarly() {
        KekropDatabaseExtension extension =
                KekropDatabaseExtension.builder()
                        .jdbcUrlVariable(URL_VAR)
                        .jdbcUrlDefault(URL)
                        .build();

        extension.acquireProvider();
        ConnectionSettings outer = extension.settings();
        extension.acquireProvider();
        extension.releaseProvider();

        assertThat(extension.settings()).isSameAs(outer);
    }

    @Test
    @DisplayName(
            "no database can be named at all: the failure names the variable and refuses to skip")
    void noDatabaseNamedFailsFast() {
        // Pinned to mode 1 on purpose: under the automatic rule this fixture would now reach
        // the Testcontainers mode and, on a machine with a Docker daemon, actually start a
        // container -
        // which is the correct behaviour and exactly what this test is NOT about. The "neither mode
        // can
        // serve" failure is TestkitWithoutTestcontainersTest's, in the surefire execution where the
        // absence is real rather than simulated.
        KekropDatabaseExtension extension =
                KekropDatabaseExtension.builder()
                        .jdbcUrlVariable(URL_VAR)
                        .environment(Map.<String, String>of()::get)
                        .mode(TestDatabaseMode.ENVIRONMENT)
                        .build();

        assertThatThrownBy(extension::acquireProvider)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining(EnvironmentDatabaseProvider.ID)
                .hasMessageContaining(URL_VAR)
                .hasMessageContaining("never skips a test");
    }

    // Pins DATABASE-TESTKIT-BUILDER-1
    @Test
    @DisplayName(
            "every mode but TESTCONTAINERS requires the URL variable, AUTOMATIC and ENVIRONMENT included")
    void everyModeButTestcontainersRequiresTheUrlVariable() {
        for (TestDatabaseMode mode : TestDatabaseMode.values()) {
            if (mode == TestDatabaseMode.TESTCONTAINERS) {
                assertThat(KekropDatabaseExtension.builder().mode(mode).build())
                        .as(
                                "a fixture pinned to TESTCONTAINERS reads no variable, so it needs none")
                        .isNotNull();
                continue;
            }
            assertThatThrownBy(() -> KekropDatabaseExtension.builder().mode(mode).build())
                    .as("mode(%s) must still require jdbcUrlVariable(...)", mode)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageContaining("requires jdbcUrlVariable(...)")
                    .hasMessageContaining("mode(TestDatabaseMode.TESTCONTAINERS)");
        }
    }

    // Pins DATABASE-TESTKIT-BUILDER-2
    @Test
    @DisplayName(
            "a user default or a password default with no variable beside it is refused under every mode")
    void userAndPasswordDefaultsRequireTheirVariableUnderEveryMode() {
        for (TestDatabaseMode mode : TestDatabaseMode.values()) {
            assertThatThrownBy(() ->
                            KekropDatabaseExtension.builder()
                                    .mode(mode)
                                    .jdbcUrlVariable(URL_VAR)
                                    .userDefault("myapp_it")
                                    .build())
                    .as("mode(%s) must not let a userDefault with no userVariable through", mode)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageContaining("userDefault(...) was given without userVariable(...)")
                    .hasMessageContaining("Name the variable too.");
            assertThatThrownBy(() ->
                            KekropDatabaseExtension.builder()
                                    .mode(mode)
                                    .jdbcUrlVariable(URL_VAR)
                                    .passwordDefault("secret")
                                    .build())
                    .as(
                            "mode(%s) must not let a passwordDefault with no passwordVariable through",
                            mode)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageContaining(
                            "passwordDefault(...) was given without passwordVariable(...)")
                    .hasMessageContaining("Name the variable too.");
        }
    }

    // Pins DATABASE-TESTKIT-BUILDER-4
    @Test
    @DisplayName(
            "a setting the pinned mode ignores is accepted: a URL variable under TESTCONTAINERS, an image under ENVIRONMENT")
    void aSettingThePinnedModeIgnoresIsAccepted() {
        assertThat(
                        KekropDatabaseExtension.builder()
                                .mode(TestDatabaseMode.TESTCONTAINERS)
                                .jdbcUrlVariable("X")
                                .build())
                .isNotNull();
        assertThat(
                        KekropDatabaseExtension.builder()
                                .mode(TestDatabaseMode.ENVIRONMENT)
                                .jdbcUrlVariable(URL_VAR)
                                .containerImage("pgvector/pgvector:pg17")
                                .build())
                .isNotNull();
    }

    // Pins DATABASE-TESTKIT-BUILDER-5
    @Test
    @DisplayName("every setter refuses a null argument with a NullPointerException")
    @SuppressWarnings(
            "DataFlowIssue") // the null is the point: each setter must refuse it, not tolerate it
    void everySetterRefusesNull() {
        assertRefusesNull(builder -> builder.jdbcUrlVariable(null));
        assertRefusesNull(builder -> builder.jdbcUrlDefault(null));
        assertRefusesNull(builder -> builder.userVariable(null));
        assertRefusesNull(builder -> builder.userDefault(null));
        assertRefusesNull(builder -> builder.passwordVariable(null));
        assertRefusesNull(builder -> builder.passwordDefault(null));
        assertRefusesNull(builder -> builder.environment(null));
        assertRefusesNull(builder -> builder.databaseName(null));
        assertRefusesNull(builder -> builder.tableNamePrefix(null));
        assertRefusesNull(builder -> builder.mode(null));
        assertRefusesNull(builder -> builder.containerImage(null));
    }

    // Pins DATABASE-TESTKIT-BUILDER-5
    // Pins DATABASE-TESTKIT-ENVIRONMENT-8
    @Test
    @DisplayName("without an environment(...) call the lookup is the real process environment")
    void theDefaultLookupIsTheProcessEnvironment() {
        Map.Entry<String, String> real =
                System.getenv().entrySet().stream()
                        .filter(entry -> !entry.getValue().isBlank())
                        .findFirst()
                        .orElseThrow(() ->
                                new AssertionError(
                                        "the process environment has no non-blank variable"));
        KekropDatabaseExtension extension =
                KekropDatabaseExtension.builder()
                        .jdbcUrlVariable(real.getKey())
                        .mode(TestDatabaseMode.ENVIRONMENT)
                        .build();

        extension.acquireProvider();

        assertThat(extension.settings().jdbcUrl()).isEqualTo(real.getValue());
    }

    // Pins DATABASE-TESTKIT-BUILDER-5
    @Test
    @DisplayName("the default mode is AUTOMATIC and the default image is the framework's own pin")
    void theDefaultModeAndImageAreTheFrameworksOwn() {
        KekropDatabaseExtension fixture =
                KekropDatabaseExtension.builder().jdbcUrlVariable(URL_VAR).build();

        assertThat(fixture.candidates())
                .extracting(TestDatabaseProvider::id)
                .containsExactly(EnvironmentDatabaseProvider.ID, TestcontainersDatabaseProvider.ID);
        assertThat(fixture.candidates().get(1).remedy())
                .contains(TestcontainersDatabaseProvider.DEFAULT_IMAGE);
    }

    /** Applies the setter to a fresh builder and expects it to refuse the null argument it is handed. */
    private static void assertRefusesNull(
            @NotNull Consumer<KekropDatabaseExtension.Builder> setter) {
        KekropDatabaseExtension.Builder builder = KekropDatabaseExtension.builder();
        assertThatThrownBy(() -> setter.accept(builder)).isInstanceOf(NullPointerException.class);
    }
}

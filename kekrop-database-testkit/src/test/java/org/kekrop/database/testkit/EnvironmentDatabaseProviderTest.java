package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.testkit.EnvironmentDatabaseProvider.Binding;
import org.kekrop.database.testkit.EnvironmentDatabaseProvider.EnvironmentLookup;

/**
 * Settings resolution for mode 1: the environment present, absent and partial, plus the
 * blank-is-unset rule and the availability rule.
 *
 * <p>The environment is supplied through {@link EnvironmentLookup} rather than the real process
 * environment — which a JVM cannot modify for itself — so every case below is a real resolution through
 * the production code path, not a simulation of one.
 */
class EnvironmentDatabaseProviderTest {

    private static final String URL_VAR = "MYAPP_IT_JDBC_URL";
    private static final String USER_VAR = "MYAPP_IT_DB_USER";
    private static final String PASSWORD_VAR = "MYAPP_IT_DB_PASSWORD";

    private static final String URL_DEFAULT = "jdbc:postgresql://localhost:5432/myapp_it";
    private static final String USER_DEFAULT = "myapp_it";
    private static final String PASSWORD_DEFAULT = "myapp_it_secret";

    // Pins DATABASE-TESTKIT-ENVIRONMENT-1
    @Test
    @DisplayName("every variable set: the environment wins over every default")
    void environmentWinsOverDefaults() {
        try (EnvironmentDatabaseProvider provider =
                withDefaults(
                        environment(
                                Map.of(
                                        URL_VAR, "jdbc:postgresql://db:5432/ci",
                                        USER_VAR, "ci_user",
                                        PASSWORD_VAR, "ci_password")))) {

            assertThat(provider.isAvailable()).isTrue();
            assertThat(provider.acquire())
                    .isEqualTo(
                            new ConnectionSettings(
                                    "jdbc:postgresql://db:5432/ci", "ci_user", "ci_password"));
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-1
    @Test
    @DisplayName("nothing set: every default is used and the provider is still available")
    void fallsBackToDefaults() {
        try (EnvironmentDatabaseProvider provider = withDefaults(environment(Map.of()))) {

            assertThat(provider.isAvailable()).isTrue();
            assertThat(provider.acquire())
                    .isEqualTo(new ConnectionSettings(URL_DEFAULT, USER_DEFAULT, PASSWORD_DEFAULT));
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-1
    @Test
    @DisplayName("partial environment: each value falls back independently of the others")
    void resolvesEachValueIndependently() {
        try (EnvironmentDatabaseProvider provider =
                withDefaults(environment(Map.of(USER_VAR, "ci_user")))) {

            assertThat(provider.acquire())
                    .isEqualTo(new ConnectionSettings(URL_DEFAULT, "ci_user", PASSWORD_DEFAULT));
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-2
    @Test
    @DisplayName("a declared-but-blank variable is treated as unset")
    void blankIsUnset() {
        try (EnvironmentDatabaseProvider provider =
                withDefaults(
                        environment(
                                Map.of(
                                        URL_VAR, "   ",
                                        USER_VAR, "")))) {

            assertThat(provider.acquire())
                    .isEqualTo(new ConnectionSettings(URL_DEFAULT, USER_DEFAULT, PASSWORD_DEFAULT));
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-2
    // Pins DATABASE-TESTKIT-ENVIRONMENT-3
    @Test
    @DisplayName("a blank default is unset too: it must not make the provider claim availability")
    void blankDefaultIsUnset() {
        try (EnvironmentDatabaseProvider provider =
                new EnvironmentDatabaseProvider(
                        new Binding(URL_VAR, "  "), null, null, environment(Map.of()))) {

            assertThat(provider.isAvailable()).isFalse();
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-2
    @Test
    @DisplayName(
            "a blank default for an optional value resolves to absent, not to the blank string")
    void blankDefaultResolvesToAbsent() {
        try (EnvironmentDatabaseProvider provider =
                new EnvironmentDatabaseProvider(
                        new Binding(URL_VAR, URL_DEFAULT),
                        new Binding(USER_VAR, "  "),
                        new Binding(PASSWORD_VAR, ""),
                        environment(Map.of()))) {

            assertThat(provider.acquire())
                    .isEqualTo(new ConnectionSettings(URL_DEFAULT, null, null));
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-3
    @Test
    @DisplayName("no URL from the environment and no URL default: the provider is unavailable")
    void unavailableWithoutAnyUrl() {
        try (EnvironmentDatabaseProvider provider =
                new EnvironmentDatabaseProvider(
                        new Binding(URL_VAR, null),
                        new Binding(USER_VAR, USER_DEFAULT),
                        new Binding(PASSWORD_VAR, PASSWORD_DEFAULT),
                        environment(Map.of()))) {

            assertThat(provider.isAvailable()).isFalse();
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-3
    @Test
    @DisplayName(
            "a missing user is not unavailability: credentials may live in the URL or in trust auth")
    void availableWithoutCredentials() {
        try (EnvironmentDatabaseProvider provider =
                new EnvironmentDatabaseProvider(
                        new Binding(URL_VAR, URL_DEFAULT), null, null, environment(Map.of()))) {

            assertThat(provider.isAvailable()).isTrue();
            assertThat(provider.acquire())
                    .isEqualTo(new ConnectionSettings(URL_DEFAULT, null, null));
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-4
    @Test
    @DisplayName(
            "acquire() without an available URL names the remedy rather than dereferencing null")
    void acquireWithoutUrlFailsWithRemedy() {
        try (EnvironmentDatabaseProvider provider =
                new EnvironmentDatabaseProvider(
                        new Binding(URL_VAR, null),
                        new Binding(USER_VAR, null),
                        new Binding(PASSWORD_VAR, null),
                        environment(Map.of()))) {

            assertThatThrownBy(provider::acquire)
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageStartingWith("No JDBC URL is available: " + provider.remedy())
                    .hasMessageContaining(URL_VAR)
                    .hasMessageContaining(USER_VAR)
                    .hasMessageContaining(PASSWORD_VAR)
                    .hasMessageContaining("set " + URL_VAR);
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-5
    @Test
    @DisplayName("the remedy names only the variables this provider was actually given")
    void remedyNamesOnlyConfiguredVariables() {
        try (EnvironmentDatabaseProvider provider =
                new EnvironmentDatabaseProvider(
                        new Binding(URL_VAR, null), null, null, environment(Map.of()))) {

            assertThat(provider.remedy()).contains(URL_VAR).doesNotContain(USER_VAR, PASSWORD_VAR);
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-7
    @Test
    @DisplayName("id() is the token the selector's message names this mode by")
    void identifiesItself() {
        try (EnvironmentDatabaseProvider provider = withDefaults(environment(Map.of()))) {
            assertThat(provider.id()).isEqualTo(EnvironmentDatabaseProvider.ID);
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-7
    @Test
    @DisplayName("close() owns nothing and stays usable: the database is someone else's to stop")
    void closeIsANoOp() {
        EnvironmentDatabaseProvider provider = withDefaults(environment(Map.of()));

        provider.close();
        provider.close();

        assertThat(provider.isAvailable()).isTrue();
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-6
    @Test
    @DisplayName("a blank variable name is rejected where it is written, not where it is read")
    void blankVariableNameIsRejected() {
        assertThatThrownBy(() -> new Binding("  ", URL_DEFAULT))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("must not be blank");
    }

    private static EnvironmentDatabaseProvider withDefaults(EnvironmentLookup environment) {
        return new EnvironmentDatabaseProvider(
                new Binding(URL_VAR, URL_DEFAULT),
                new Binding(USER_VAR, USER_DEFAULT),
                new Binding(PASSWORD_VAR, PASSWORD_DEFAULT),
                environment);
    }

    private static EnvironmentLookup environment(Map<String, String> values) {
        return values::get;
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-5
    @Test
    @DisplayName(
            "the remedy reads exactly as documented for a URL alone, a URL and user, and all three")
    void remedyTextFollowsTheBindingsGiven() {
        String tail =
                " to point at a running database, or give the testkit a default JDBC URL so it has "
                        + "one without the environment";

        try (EnvironmentDatabaseProvider urlOnly =
                        new EnvironmentDatabaseProvider(
                                new Binding(URL_VAR, null), null, null, environment(Map.of()));
                EnvironmentDatabaseProvider withUser =
                        new EnvironmentDatabaseProvider(
                                new Binding(URL_VAR, null),
                                new Binding(USER_VAR, null),
                                null,
                                environment(Map.of()));
                EnvironmentDatabaseProvider withBoth =
                        new EnvironmentDatabaseProvider(
                                new Binding(URL_VAR, null),
                                new Binding(USER_VAR, null),
                                new Binding(PASSWORD_VAR, null),
                                environment(Map.of()))) {

            assertThat(urlOnly.remedy()).isEqualTo("set " + URL_VAR + tail);
            assertThat(withUser.remedy())
                    .isEqualTo("set " + URL_VAR + " (and " + USER_VAR + ")" + tail);
            assertThat(withBoth.remedy())
                    .isEqualTo(
                            "set "
                                    + URL_VAR
                                    + " (and "
                                    + USER_VAR
                                    + "/"
                                    + PASSWORD_VAR
                                    + ")"
                                    + tail);
        }
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-6
    @Test
    @DisplayName("a null variable name is a NullPointerException, a null default is legitimate")
    @SuppressWarnings(
            "DataFlowIssue") // the null variable is the point: it must be refused, not tolerated
    void nullVariableIsRefusedAndNullDefaultIsAccepted() {
        assertThatThrownBy(() -> new Binding(null, URL_DEFAULT))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Binding("  ", URL_DEFAULT))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("Name the variable your own project uses");

        assertThat(new Binding(URL_VAR, null).defaultValue()).isNull();
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-8
    @Test
    @DisplayName("a lookup answering null means unset, and a null lookup is refused")
    @SuppressWarnings(
            "DataFlowIssue") // the null lookup is the point: it must be refused, not tolerated
    void aNullAnswerMeansUnsetAndANullLookupIsRefused() {
        try (EnvironmentDatabaseProvider provider = withDefaults(name -> null)) {
            assertThat(provider.acquire())
                    .isEqualTo(new ConnectionSettings(URL_DEFAULT, USER_DEFAULT, PASSWORD_DEFAULT));
        }

        assertThatThrownBy(() ->
                        new EnvironmentDatabaseProvider(
                                        new Binding(URL_VAR, URL_DEFAULT), null, null, null)
                                .close())
                .isInstanceOf(NullPointerException.class);
    }
}

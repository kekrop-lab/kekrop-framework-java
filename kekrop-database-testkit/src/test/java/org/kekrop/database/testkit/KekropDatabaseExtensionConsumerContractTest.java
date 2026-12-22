package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The contract an <b>external consumer</b> of this published artifact actually sees, exercised end to end
 * through the builder rather than through {@link EnvironmentDatabaseProvider} directly: the variable names
 * and defaults are the caller's, blank is unset on both sources, and a fixture that has been released can
 * be acquired again.
 *
 * <p><b>Scope, stated rather than implied.</b> Everything here stops at the point a connection would be
 * attempted — that is the whole of the fixture's behaviour that is reachable without a live PostgreSQL,
 * and the rest needs a live PostgreSQL and is not exercised here.
 *
 * <p><b>Two instances, one class: what is and is not pinned.</b> Registering two fixtures on one test
 * class is unsupported (competing {@code ParameterResolver}s, and each fixture's own whole-schema reset
 * destroying the other's tables) — see {@code KekropDatabaseExtension}'s "One fixture per test class"
 * paragraph. What the test below pins is different: two <i>instances</i> hold their provider state
 * independently of each other, with no shared static state between them, which is what the
 * per-instance store namespace is for.
 */
class KekropDatabaseExtensionConsumerContractTest {

    private static final String URL_VAR = "MYAPP_IT_JDBC_URL";
    private static final String USER_VAR = "MYAPP_IT_DB_USER";
    private static final String PASSWORD_VAR = "MYAPP_IT_DB_PASSWORD";
    private static final String URL = "jdbc:postgresql://localhost:5432/myapp_it";

    // Pins DATABASE-TESTKIT-ENVIRONMENT-1
    // Pins DATABASE-TESTKIT-ENVIRONMENT-8
    // Pins DATABASE-TESTKIT-FIXTURE-6
    @Test
    @DisplayName("the caller's own variable names carry all three values through the builder")
    void callerNamedVariablesCarryAllThreeValues() {
        KekropDatabaseExtension extension =
                fixture(
                        Map.of(
                                URL_VAR, "jdbc:postgresql://db:5432/ci",
                                USER_VAR, "ci_user",
                                PASSWORD_VAR, "ci_secret"));

        extension.acquireProvider();

        ConnectionSettings settings = extension.settings();
        assertThat(settings.jdbcUrl()).isEqualTo("jdbc:postgresql://db:5432/ci");
        assertThat(settings.user()).isEqualTo("ci_user");
        assertThat(settings.password()).isEqualTo("ci_secret");
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-1
    @Test
    @DisplayName("an empty environment falls back to the caller's own defaults, value by value")
    void anEmptyEnvironmentFallsBackToTheCallersDefaults() {
        KekropDatabaseExtension extension = fixture(Map.of());

        extension.acquireProvider();

        ConnectionSettings settings = extension.settings();
        assertThat(settings.jdbcUrl()).isEqualTo(URL);
        assertThat(settings.user()).isEqualTo("myapp_it");
        assertThat(settings.password()).isEqualTo("myapp_it_secret");
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-2
    @Test
    @DisplayName("a declared-but-blank variable is unset, so the caller's default still wins")
    void aBlankVariableFallsBackToTheDefault() {
        KekropDatabaseExtension extension =
                fixture(
                        Map.of(
                                URL_VAR, "   ",
                                USER_VAR, "",
                                PASSWORD_VAR, "\t"));

        extension.acquireProvider();

        ConnectionSettings settings = extension.settings();
        assertThat(settings.jdbcUrl()).isEqualTo(URL);
        assertThat(settings.user()).isEqualTo("myapp_it");
        assertThat(settings.password()).isEqualTo("myapp_it_secret");
    }

    // Pins DATABASE-TESTKIT-ENVIRONMENT-6
    @Test
    @DisplayName(
            "a blank variable NAME is refused, naming what a consumer should have written instead")
    void aBlankVariableNameIsRefused() {
        assertThatThrownBy(() -> KekropDatabaseExtension.builder().jdbcUrlVariable("   ").build())
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("must not be")
                .hasMessageContaining("blank");
    }

    // Pins DATABASE-TESTKIT-FIXTURE-1
    @Test
    @DisplayName(
            "a released fixture acquires afresh, so a second test class starts from nothing kept")
    void aReleasedFixtureAcquiresAfresh() {
        KekropDatabaseExtension extension =
                fixture(Map.of(URL_VAR, "jdbc:postgresql://db:5432/first"));

        extension.acquireProvider();
        assertThat(extension.settings().jdbcUrl()).isEqualTo("jdbc:postgresql://db:5432/first");
        extension.releaseProvider();

        extension.acquireProvider();
        assertThat(extension.settings().jdbcUrl()).isEqualTo("jdbc:postgresql://db:5432/first");
    }

    /**
     * Instance independence, not the withdrawn "two fixtures on one test class" shape (see this class's
     * own Javadoc): two extensions built separately resolve, hold and release their provider state
     * without touching each other's, because nothing about that state is static. Registering both on one
     * test class is a different question, and the answer to it is no.
     */
    // Pins DATABASE-TESTKIT-FIXTURE-8
    @Test
    @DisplayName("two extension instances hold and release their provider state independently")
    void twoInstancesKeepIndependentProviderState() {
        KekropDatabaseExtension first =
                KekropDatabaseExtension.builder()
                        .jdbcUrlVariable(URL_VAR)
                        .jdbcUrlDefault("jdbc:postgresql://localhost:5432/orders")
                        .environment(Map.<String, String>of()::get)
                        .databaseName("orders")
                        .tableNamePrefix("orders_")
                        .build();
        KekropDatabaseExtension second =
                KekropDatabaseExtension.builder()
                        .jdbcUrlVariable(URL_VAR)
                        .jdbcUrlDefault("jdbc:postgresql://localhost:5432/invoices")
                        .environment(Map.<String, String>of()::get)
                        .databaseName("invoices")
                        .tableNamePrefix("invoices_")
                        .build();

        first.acquireProvider();
        second.acquireProvider();

        assertThat(first.settings().jdbcUrl()).isEqualTo("jdbc:postgresql://localhost:5432/orders");
        assertThat(second.settings().jdbcUrl())
                .isEqualTo("jdbc:postgresql://localhost:5432/invoices");

        second.releaseProvider();

        assertThat(first.settings().jdbcUrl()).isEqualTo("jdbc:postgresql://localhost:5432/orders");
    }

    private static KekropDatabaseExtension fixture(Map<String, String> environment) {
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable(URL_VAR)
                .jdbcUrlDefault(URL)
                .userVariable(USER_VAR)
                .userDefault("myapp_it")
                .passwordVariable(PASSWORD_VAR)
                .passwordDefault("myapp_it_secret")
                .environment(environment::get)
                .build();
    }
}

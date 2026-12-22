package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.EnvironmentDatabaseProvider;
import org.kekrop.database.testkit.EnvironmentDatabaseProvider.Binding;
import org.kekrop.database.testkit.TestDatabaseProvider;
import org.kekrop.database.testkit.TestcontainersDatabaseProvider;

/**
 * The rig's binding table, {@link ItDatabaseSettings}, against the live rig database.
 *
 * <p><b>No seam is added to {@code ItDatabaseSettings} for these checks.</b> Its candidate list is a
 * private method, so the list the rig really builds is read through reflection (a test-only read of a
 * private member of this module's own test code, nothing that changes behaviour), and everything that
 * depends on the process environment is asserted in whichever of the two states this run is in, never
 * skipped: the CI run names a database through the variables, a local run names none.
 */
class ItDatabaseSettingsIT {

    // Pins DATABASE-IT-SETTINGS-1
    @Test
    @DisplayName(
            "the rig is bound to exactly KEKROP_IT_JDBC_URL, KEKROP_IT_DB_USER and KEKROP_IT_DB_PASSWORD")
    void theRigIsBoundToTheThreeDocumentedVariables() {
        assertThat(ItDatabaseSettings.ENV_JDBC_URL).isEqualTo("KEKROP_IT_JDBC_URL");
        assertThat(ItDatabaseSettings.ENV_USER).isEqualTo("KEKROP_IT_DB_USER");
        assertThat(ItDatabaseSettings.ENV_PASSWORD).isEqualTo("KEKROP_IT_DB_PASSWORD");
    }

    // Pins DATABASE-IT-SETTINGS-2
    @Test
    @DisplayName(
            "the candidates are the named database first, then a container on the testkit's default image")
    void theCandidatesAreTheNamedDatabaseThenTheSelfStartedContainer() throws Exception {
        List<TestDatabaseProvider> candidates = candidates();
        try {
            assertThat(candidates)
                    .extracting(TestDatabaseProvider::id)
                    .containsExactly(
                            EnvironmentDatabaseProvider.ID, TestcontainersDatabaseProvider.ID);
            assertThat(candidates.getFirst()).isInstanceOf(EnvironmentDatabaseProvider.class);
            assertThat(candidates.get(1)).isInstanceOf(TestcontainersDatabaseProvider.class);
            assertThat(candidates.getFirst().remedy())
                    .contains(
                            ItDatabaseSettings.ENV_JDBC_URL,
                            ItDatabaseSettings.ENV_USER,
                            ItDatabaseSettings.ENV_PASSWORD);
            assertThat(candidates.get(1).remedy())
                    .contains(TestcontainersDatabaseProvider.DEFAULT_IMAGE);
        } finally {
            closeAll(candidates);
        }
    }

    // Pins DATABASE-IT-SETTINGS-2
    @Test
    @DisplayName(
            "when the variables name a database it wins; when they name none, the container serves")
    void aNamedDatabaseWinsAndOtherwiseTheContainerServes() throws Exception {
        String named = System.getenv(ItDatabaseSettings.ENV_JDBC_URL);
        List<TestDatabaseProvider> candidates = candidates();
        try {
            ConnectionSettings resolved = ItDatabaseSettings.resolve();

            if (named != null && !named.isBlank()) {
                assertThat(candidates.getFirst().isAvailable()).isTrue();
                assertThat(resolved.jdbcUrl()).isEqualTo(named);
            } else {
                assertThat(candidates.getFirst().isAvailable())
                        .as(
                                "no variable names a database, so the named-database candidate cannot serve")
                        .isFalse();
                assertThat(candidates.get(1).isAvailable()).isTrue();
                assertThat(resolved.jdbcUrl()).startsWith("jdbc:postgresql://");
            }
        } finally {
            closeAll(candidates);
        }
    }

    // Pins DATABASE-IT-SETTINGS-3
    @Test
    @DisplayName(
            "none of the three bindings carries a default, so unset or blank means no database was named")
    void noBindingCarriesADefaultSoUnsetOrBlankMeansNothingWasNamed() throws Exception {
        List<TestDatabaseProvider> candidates = candidates();
        try {
            Binding url = binding(candidates.getFirst(), "jdbcUrl");
            Binding user = binding(candidates.getFirst(), "user");
            Binding password = binding(candidates.getFirst(), "password");

            assertThat(url.variable()).isEqualTo(ItDatabaseSettings.ENV_JDBC_URL);
            assertThat(user.variable()).isEqualTo(ItDatabaseSettings.ENV_USER);
            assertThat(password.variable()).isEqualTo(ItDatabaseSettings.ENV_PASSWORD);
            assertThat(url.defaultValue()).isNull();
            assertThat(user.defaultValue()).isNull();
            assertThat(password.defaultValue()).isNull();

            // The rig's own bindings, resolved over environments built here: an unset or blank URL
            // leaves the environment candidate unavailable, and a blank user or password next to a
            // set
            // URL supplies no credentials at all.
            try (EnvironmentDatabaseProvider unset =
                            new EnvironmentDatabaseProvider(url, user, password, name -> null);
                    EnvironmentDatabaseProvider blank =
                            new EnvironmentDatabaseProvider(url, user, password, name -> "   ");
                    EnvironmentDatabaseProvider blankCredentials =
                            new EnvironmentDatabaseProvider(
                                    url,
                                    user,
                                    password,
                                    Map.of(
                                                    ItDatabaseSettings.ENV_JDBC_URL,
                                                    "jdbc:postgresql://h/d",
                                                    ItDatabaseSettings.ENV_USER,
                                                    " ",
                                                    ItDatabaseSettings.ENV_PASSWORD,
                                                    "")
                                            ::get)) {
                assertThat(unset.isAvailable()).isFalse();
                assertThat(blank.isAvailable()).isFalse();
                assertThat(blankCredentials.acquire())
                        .isEqualTo(new ConnectionSettings("jdbc:postgresql://h/d", null, null));
            }
        } finally {
            closeAll(candidates);
        }
    }

    // Not a pin of the whole "acquired once, cached, released from a shutdown hook" statement: the
    // hook
    // and the at-most-once acquisition cannot be observed without a seam in ItDatabaseSettings.
    @Test
    @DisplayName(
            "resolve() returns the cached settings on every later call, without selecting again")
    void resolveReturnsTheCachedSettingsOnEveryLaterCall() {
        ConnectionSettings first = ItDatabaseSettings.resolve();
        ConnectionSettings second = ItDatabaseSettings.resolve();

        assertThat(second).isSameAs(first);
    }

    // Pins DATABASE-IT-SETTINGS-7
    @Test
    @DisplayName("open() opens a fresh, usable physical connection on every call")
    void openOpensAFreshUsableConnectionOnEveryCall() throws SQLException {
        try (Connection first = ItDatabaseSettings.open();
                Connection second = ItDatabaseSettings.open()) {
            assertThat(first).isNotSameAs(second);
            assertThat(first.isValid(5)).isTrue();
            assertThat(second.isValid(5)).isTrue();
        }
    }

    @SuppressWarnings("unchecked") // the private method is declared to return exactly this type
    private static @NotNull List<TestDatabaseProvider> candidates() throws Exception {
        Method method = ItDatabaseSettings.class.getDeclaredMethod("candidates");
        method.setAccessible(true);
        try {
            return (List<TestDatabaseProvider>) method.invoke(null);
        } catch (InvocationTargetException failure) {
            throw new AssertionError("ItDatabaseSettings.candidates() failed", failure.getCause());
        }
    }

    private static @NotNull Binding binding(
            @NotNull TestDatabaseProvider provider, @NotNull String field)
            throws ReflectiveOperationException {
        Field member = EnvironmentDatabaseProvider.class.getDeclaredField(field);
        member.setAccessible(true);
        Binding binding = (Binding) member.get(provider);
        assertThat(binding).as("the rig binds %s", field).isNotNull();
        return binding;
    }

    private static void closeAll(@NotNull List<TestDatabaseProvider> providers) {
        providers.forEach(TestDatabaseProvider::close);
    }
}

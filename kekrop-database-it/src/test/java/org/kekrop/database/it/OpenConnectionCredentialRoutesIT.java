package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.testkit.ConnectionSettings;

/**
 * The {@code user == null} route of the testkit's published {@link ConnectionSettings#openConnection},
 * exercised against a <b>real</b> PostgreSQL driver and a real server.
 *
 * <p><b>What was missing, and what this class supplies.</b> Every other IT in this rig reaches
 * {@code openConnection} through {@link ItDatabaseSettings#open}, which always resolves a
 * non-{@code null} user from the {@code KEKROP_IT_*} bindings — so the published method's other half
 * had no live coverage anywhere in this repository. Its documented reason for existing is that a
 * caller may carry credentials in the URL (or use trust authentication) and pass no user; nothing
 * demonstrated that such a call actually yields a <i>usable</i> connection. This class does.
 *
 * <p><b>What this class is NOT, stated plainly because the distinction is the whole point.</b> It is
 * <b>not</b> the oracle for the {@code user != null} branch, and it must not be read as one.
 * {@code ConnectionSettingsTest#openConnectionSendsNothingWhenAPasswordHasNoUser} in
 * {@code kekrop-database-testkit} is that oracle, and the only one: it is the single input where the
 * two {@code DriverManager} overloads differ. Measured, not assumed — with the ternary removed from
 * {@code openConnection} this whole class stays green, because a {@code (null, null)} pair is
 * byte-identical between the overloads, and a password sent with no user fails against this server for
 * a reason of the server's own (an unresolvable role) rather than because the branch dropped it. A
 * live test asserting the branch here would be green either way — an empty oracle,
 * which is not worth keeping.
 */
class OpenConnectionCredentialRoutesIT {

    // Pins DATABASE-IT-SUITES-5
    @Test
    @DisplayName(
            "credentials in the URL and no user set: openConnection() opens a usable connection")
    void urlBorneCredentialsOpenAConnectionWithNoUserSet() throws SQLException {
        ConnectionSettings resolved = ItDatabaseSettings.resolve();
        ConnectionSettings urlOnly =
                new ConnectionSettings(urlWithCredentials(resolved), null, null);

        try (Connection connection = urlOnly.openConnection();
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("SELECT 1")) {

            assertThat(row.next()).isTrue();
            assertThat(row.getInt(1)).isEqualTo(1);
        }
    }

    // Pins DATABASE-IT-SUITES-5
    @Test
    @DisplayName("the same server over the ordinary route: a user/password pair opens a connection")
    void aUserAndPasswordPairOpensAConnection() throws SQLException {
        ConnectionSettings resolved = ItDatabaseSettings.resolve();

        // Keeps the test above from passing for an uninteresting reason: both reach the same server
        // with the same credentials, and differ only in whether they travel in the URL or beside
        // it.
        try (Connection connection = resolved.openConnection()) {
            assertThat(connection.isClosed()).isFalse();
        }
    }

    /**
     * Folds the resolved user and password into the JDBC URL's own query string — the shape the
     * {@code user == null} route is documented for. Percent-encoded, so a credential carrying
     * {@code &} or {@code =} could not silently reshape the URL.
     */
    private static String urlWithCredentials(ConnectionSettings settings) {
        assertThat(settings.user()).as("this rig always resolves a user").isNotNull();
        assertThat(settings.password()).as("this rig always resolves a password").isNotNull();

        String separator = settings.jdbcUrl().contains("?") ? "&" : "?";
        return settings.jdbcUrl()
                + separator
                + "user="
                + URLEncoder.encode(settings.user(), StandardCharsets.UTF_8)
                + "&password="
                + URLEncoder.encode(settings.password(), StandardCharsets.UTF_8);
    }
}

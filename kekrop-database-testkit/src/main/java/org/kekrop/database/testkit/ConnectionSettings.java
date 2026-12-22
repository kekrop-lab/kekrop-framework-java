package org.kekrop.database.testkit;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The three values needed to reach a test database: JDBC URL, user, password.
 *
 * <p>Deliberately <b>not</b> a {@code KekropDatabaseConfig}: that record additionally carries the
 * registry name, table-name prefix, dialect key, pool size and orphan policy — framework-level choices a
 * <i>provider</i> has no business deciding. A provider answers "where is the database and who am I",
 * and nothing else; {@link KekropDatabaseExtension} is what combines this with the caller's own
 * framework-level parameters.
 *
 * <p>Immutable value carrier: a Java 21 record, the same idiom {@code KekropDatabaseConfig} and the
 * {@code kekrop-database-core} metadata descriptors use for a write-once value.
 *
 * @param jdbcUrl  the JDBC URL to connect with, never blank
 * @param user     the database user, or {@code null} to omit credentials from the connect call — some
 *                 setups authenticate through the URL itself or through trust auth
 * @param password the database password; meaningless when {@code user} is {@code null}
 */
public record ConnectionSettings(
        @NotNull String jdbcUrl, @Nullable String user, @Nullable String password) {

    /**
     * @throws NullPointerException   if {@code jdbcUrl} is {@code null}
     * @throws KekropTestkitException if {@code jdbcUrl} is blank — an empty URL reaches {@code
     *                                DriverManager} as "no suitable driver", a message that names
     *                                neither the real problem nor its remedy
     */
    public ConnectionSettings {
        Objects.requireNonNull(jdbcUrl, "jdbcUrl");
        if (jdbcUrl.isBlank()) {
            throw new KekropTestkitException("ConnectionSettings.jdbcUrl must not be blank.");
        }
    }

    /**
     * Opens one fresh physical {@link Connection} against these settings.
     *
     * <p><b>The caller owns the connection and must close it</b> — use it in a try-with-resources. It is
     * <b>unpooled</b>: a plain {@code DriverManager} connection, deliberately not one borrowed from
     * {@code kekrop-database-core}'s {@code ConnectionPool}. Pooling belongs to {@code KekropDatabase}'s
     * own lifecycle, a test asserting directly against the database wants a connection it controls, and
     * the schema-reset path needs one <i>before</i> any {@code KekropDatabase} exists at all.
     *
     * <p>Why this is published: {@code DATABASE-TESTKIT-SETTINGS-5}.
     *
     * <p>Credential routing: {@code DATABASE-TESTKIT-SETTINGS-3}.
     *
     * @return a newly opened connection the caller owns and must close, never {@code null}
     * @throws SQLException if the database cannot be reached — propagated unchanged, because a caller
     *                      asking for a raw JDBC connection is already in JDBC's world and is better
     *                      served by the driver's own diagnostic than by a wrapper (the same reasoning
     *                      {@link SchemaReset#resetPublicSchema(Connection)} records)
     */
    public @NotNull Connection openConnection() throws SQLException {
        return (user != null)
                ? DriverManager.getConnection(jdbcUrl, user, password)
                : DriverManager.getConnection(jdbcUrl);
    }

    /**
     * Overrides the record-generated {@code toString()} to mask {@link #password()} — the
     * component-by-component default would print it in plain text into any log line or failed-assertion
     * message this value reaches. Same reasoning, and the same shape, as {@code
     * KekropDatabaseConfig#toString()}.
     */
    @Override
    public @NotNull String toString() {
        return "ConnectionSettings[jdbcUrl="
                + jdbcUrl
                + ", user="
                + user
                + ", password="
                + ((password != null) ? "***" : "null")
                + "]";
    }
}

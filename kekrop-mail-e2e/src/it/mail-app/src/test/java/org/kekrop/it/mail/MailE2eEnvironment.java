package org.kekrop.it.mail;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The real services this sandbox runs against, read from the environment of the process that invokes the
 * outer {@code kekrop-mail-e2e} module (MAIL-E2E-MECHANISM-5). There is no fallback address: the
 * {@code mail-e2e} job of {@code .gitlab-ci.yml} is the supported way to run this oracle and it sets every
 * variable. A variable that is unset, empty or whitespace-only makes {@link #fromEnvironment()} fail fast,
 * naming every such variable in one message.
 *
 * <p>The PostgreSQL connection uses the variables of the other end-to-end rigs
 * ({@code KEKROP_IT_JDBC_URL}, {@code KEKROP_IT_DB_USER}, {@code KEKROP_IT_DB_PASSWORD}); Mailpit is described
 * by its host and its two ports.
 *
 * @param jdbcUrl        the PostgreSQL JDBC URL
 * @param dbUser         the PostgreSQL user
 * @param dbPassword     the PostgreSQL password
 * @param mailpitHost    the host Mailpit answers on, for both its SMTP port and its HTTP API
 * @param mailpitSmtp    Mailpit's SMTP port
 * @param mailpitHttp    Mailpit's HTTP API port
 */
record MailE2eEnvironment(@NotNull String jdbcUrl, @NotNull String dbUser, @NotNull String dbPassword,
                          @NotNull String mailpitHost, int mailpitSmtp, int mailpitHttp) {

    static final @NotNull String ENV_JDBC_URL = "KEKROP_IT_JDBC_URL";
    static final @NotNull String ENV_DB_USER = "KEKROP_IT_DB_USER";
    static final @NotNull String ENV_DB_PASSWORD = "KEKROP_IT_DB_PASSWORD";
    static final @NotNull String ENV_MAILPIT_HOST = "KEKROP_IT_MAILPIT_HOST";
    static final @NotNull String ENV_MAILPIT_SMTP_PORT = "KEKROP_IT_MAILPIT_SMTP_PORT";
    static final @NotNull String ENV_MAILPIT_HTTP_PORT = "KEKROP_IT_MAILPIT_HTTP_PORT";

    /**
     * Reads the six variables.
     *
     * @throws IllegalStateException when any variable is unset, empty or whitespace-only, or a port is not a
     *                               number; the message names every offending variable
     */
    static @NotNull MailE2eEnvironment fromEnvironment() {
        String jdbcUrl = System.getenv(ENV_JDBC_URL);
        String dbUser = System.getenv(ENV_DB_USER);
        String dbPassword = System.getenv(ENV_DB_PASSWORD);
        String host = System.getenv(ENV_MAILPIT_HOST);
        String smtp = System.getenv(ENV_MAILPIT_SMTP_PORT);
        String http = System.getenv(ENV_MAILPIT_HTTP_PORT);

        // One message for all gaps, so a developer fixes the environment in one round, not six.
        List<String> missing = new ArrayList<>();
        collectIfBlank(missing, ENV_JDBC_URL, jdbcUrl);
        collectIfBlank(missing, ENV_DB_USER, dbUser);
        collectIfBlank(missing, ENV_DB_PASSWORD, dbPassword);
        collectIfBlank(missing, ENV_MAILPIT_HOST, host);
        collectIfBlank(missing, ENV_MAILPIT_SMTP_PORT, smtp);
        collectIfBlank(missing, ENV_MAILPIT_HTTP_PORT, http);
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Required environment variable(s) not set or blank: "
                    + String.join(", ", missing) + ". The mail-e2e sandbox has no fallback database or "
                    + "mail catcher; it runs through the 'mail-e2e' job of .gitlab-ci.yml, which provides a "
                    + "PostgreSQL and a Mailpit and sets all six variables.");
        }
        return new MailE2eEnvironment(jdbcUrl, dbUser, dbPassword, host, port(ENV_MAILPIT_SMTP_PORT, smtp),
                port(ENV_MAILPIT_HTTP_PORT, http));
    }

    private static void collectIfBlank(@NotNull List<String> missing, @NotNull String name, @Nullable String value) {
        if (value == null || value.isBlank()) {
            missing.add(name);
        }
    }

    private static int port(@NotNull String name, @NotNull String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Environment variable " + name + " must be a port number, got '"
                    + value + "'.", e);
        }
    }
}

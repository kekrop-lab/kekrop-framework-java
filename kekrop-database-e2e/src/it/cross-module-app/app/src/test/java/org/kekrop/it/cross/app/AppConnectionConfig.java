package org.kekrop.it.cross.app;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * This sandbox's own connection parameters, read from the {@code KEKROP_IT_*} env vars — the same
 * bridge {@code entity-module}'s own {@code CrossModuleConnectionConfig} and {@code sample-app}'s own
 * {@code SampleItConnectionConfig} use (plan), copied rather than shared as a dependency:
 * this module is its own reactor child with its own test sources, and each sandbox in this rig
 * consistently carries its own copy rather than a shared one.
 *
 * <p>There is no fallback: the {@code database-e2e} job of {@code .gitlab-ci.yml} is the only supported way
 * to run this oracle and it sets all three variables. A variable that is unset, empty or whitespace-only
 * makes {@link #fromEnvironment} fail fast, naming every such variable in one message.
 *
 * @param jdbcUrl  the JDBC URL to connect with
 * @param user     the database user
 * @param password the database password
 */
public record AppConnectionConfig(@NotNull String jdbcUrl, @NotNull String user, @NotNull String password) {

    private static final @NotNull String ENV_JDBC_URL = "KEKROP_IT_JDBC_URL";
    private static final @NotNull String ENV_USER = "KEKROP_IT_DB_USER";
    private static final @NotNull String ENV_PASSWORD = "KEKROP_IT_DB_PASSWORD";

    /**
     * Reads this sandbox's connection parameters from the environment.
     *
     * @throws IllegalStateException when any of the three variables is unset, empty or whitespace-only;
     *                               the message names every missing variable
     */
    public static @NotNull AppConnectionConfig fromEnvironment() {
        String jdbcUrl = System.getenv(ENV_JDBC_URL);
        String user = System.getenv(ENV_USER);
        String password = System.getenv(ENV_PASSWORD);

        // One message for all gaps, so a developer fixes the environment in one round, not three.
        List<String> missing = new ArrayList<>();
        if (isBlank(jdbcUrl)) {
            missing.add(ENV_JDBC_URL);
        }
        if (isBlank(user)) {
            missing.add(ENV_USER);
        }
        if (isBlank(password)) {
            missing.add(ENV_PASSWORD);
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Required environment variable(s) not set or blank: "
                    + String.join(", ", missing) + ". The database-e2e sandboxes have no fallback database; "
                    + "they run through the 'database-e2e' job of .gitlab-ci.yml, which provides a PostgreSQL "
                    + "and sets all three KEKROP_IT_* variables.");
        }
        return new AppConnectionConfig(jdbcUrl, user, password);
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }
}

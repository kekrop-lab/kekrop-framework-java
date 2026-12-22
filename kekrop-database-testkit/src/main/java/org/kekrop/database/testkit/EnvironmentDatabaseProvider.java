package org.kekrop.database.testkit;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The first candidate of {@link TestDatabaseProviderSelector}'s order — the <b>explicitly named</b>
 * database: connection settings read from environment variables the caller names, with
 * caller-supplied defaults for whatever is unset.
 *
 * <p><b>The variable names are the caller's, never this module's.</b> A hand-written fixture hardcodes
 * its own project's prefix; that is internal naming with no business in a published artifact, since
 * baking one in would force every other consumer to adopt a stranger's prefix. Each value therefore
 * arrives as a {@link Binding}: the variable to read, paired with the default to use when it is
 * unset.
 *
 * <p>Resolution rule: {@code DATABASE-TESTKIT-ENVIRONMENT-1}, {@code DATABASE-TESTKIT-ENVIRONMENT-2}.
 *
 * <p>Availability: {@code DATABASE-TESTKIT-ENVIRONMENT-3}.
 *
 * <p>This provider owns nothing, so {@link #close} is a no-op: {@code DATABASE-TESTKIT-ENVIRONMENT-7}.
 */
public final class EnvironmentDatabaseProvider implements TestDatabaseProvider {

    /** This provider's {@link #id()} — also the token naming it in the selector's fail-fast message. */
    public static final @NotNull String ID = "environment";

    /**
     * One configurable value: the environment variable to read it from, and the default to fall back on
     * when that variable is unset or blank.
     *
     * <p>The two travel together rather than as two parallel parameters because they are meaningless
     * apart — a default with no variable can never be overridden, and separating them is how a name and
     * its default drift out of correspondence.
     *
     * @param variable     the environment variable name, never blank
     * @param defaultValue the value to use when the variable is unset or blank, or {@code null} for none
     */
    public record Binding(@NotNull String variable, @Nullable String defaultValue) {

        /**
         * @throws NullPointerException   if {@code variable} is {@code null}
         * @throws KekropTestkitException if {@code variable} is blank
         */
        public Binding {
            Objects.requireNonNull(variable, "variable");
            if (variable.isBlank()) {
                throw new KekropTestkitException(
                        "An environment binding needs the name of the variable to read; it must not be "
                                + "blank. Name the variable your own project uses (for example "
                                + "MYAPP_IT_JDBC_URL) — the testkit deliberately imposes no variable "
                                + "naming of its own.");
            }
        }
    }

    /**
     * Reads one named variable, returning {@code null} when it is unset.
     *
     * <p>A seam rather than a direct {@code System.getenv} call, for two reasons that both matter: the
     * process environment is not writable from a test, so resolution could otherwise not be exercised at
     * all; and it admits a programmatic override alongside real environment
     * variables under this same mode — a caller keeping its settings in a properties file or a build
     * parameter supplies its own lookup here instead of exporting variables just to be read back
     * ({@code DATABASE-TESTKIT-ENVIRONMENT-8}).
     */
    @FunctionalInterface
    public interface EnvironmentLookup {

        /**
         * @param name the variable name to read, never blank
         * @return the value, or {@code null} if this environment has no such variable
         */
        @Nullable
        String get(@NotNull String name);
    }

    private final @NotNull Binding jdbcUrl;
    private final @Nullable Binding user;
    private final @Nullable Binding password;
    private final @NotNull EnvironmentLookup environment;

    /**
     * @param jdbcUrl     where the JDBC URL comes from — the one value that decides
     *                    {@link #isAvailable()}
     * @param user        where the database user comes from, or {@code null} to never supply one
     * @param password    where the password comes from, or {@code null} to never supply one
     * @param environment how to read a variable; normally {@code System::getenv}
     * @throws NullPointerException if {@code jdbcUrl} or {@code environment} is {@code null}
     */
    public EnvironmentDatabaseProvider(
            @NotNull Binding jdbcUrl,
            @Nullable Binding user,
            @Nullable Binding password,
            @NotNull EnvironmentLookup environment) {
        this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl");
        this.user = user;
        this.password = password;
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    @Override
    public @NotNull String id() {
        return ID;
    }

    @Override
    public boolean isAvailable() {
        return resolve(jdbcUrl) != null;
    }

    @Override
    public @NotNull String remedy() {
        StringBuilder credentials = new StringBuilder();
        if (user != null) {
            credentials.append(" (and ").append(user.variable());
            if (password != null) {
                credentials.append('/').append(password.variable());
            }
            credentials.append(')');
        }
        return "set "
                + jdbcUrl.variable()
                + credentials
                + " to point at a running database, or give the "
                + "testkit a default JDBC URL so it has one without the environment";
    }

    /**
     * {@inheritDoc}
     *
     * @throws KekropTestkitException if no JDBC URL resolves — reachable only by a caller that did not
     *                                heed {@link #isAvailable()}; the message starts "No JDBC URL is
     *                                available: " and continues with {@link #remedy()}
     *                                ({@code DATABASE-TESTKIT-ENVIRONMENT-4})
     */
    @Override
    public @NotNull ConnectionSettings acquire() {
        String url = resolve(jdbcUrl);
        if (url == null) {
            // Reachable only by calling acquire() without heeding isAvailable(); the selector never
            // does, but a direct caller of this class might, and an addressed message beats an NPE.
            throw new KekropTestkitException("No JDBC URL is available: " + remedy() + ".");
        }
        return new ConnectionSettings(url, resolve(user), resolve(password));
    }

    /** No-op: the database this provider points at was provisioned by someone else, and is theirs to stop. */
    @Override
    public void close() {
        // Nothing owned, nothing to release - see the class Javadoc.
    }

    /**
     * Applies the blank-is-unset rule to <b>both</b> sources, not only to the environment. A blank
     * default is the more dangerous of the two: it would make {@link #isAvailable()} answer {@code true}
     * with no database behind it, win mode selection outright, and surface only later as {@code
     * ConnectionSettings}'s own blank-URL refusal — a message naming neither the variable nor a remedy.
     * Under {@link TestDatabaseMode#AUTOMATIC} the same blank default would silently shut the
     * Testcontainers mode out of a run where it was the only candidate that could serve.
     */
    private @Nullable String resolve(@Nullable Binding binding) {
        if (binding == null) {
            return null;
        }
        String value = environment.get(binding.variable());
        if (value != null && !value.isBlank()) {
            return value;
        }
        String fallback = binding.defaultValue();
        return (fallback != null && !fallback.isBlank()) ? fallback : null;
    }
}

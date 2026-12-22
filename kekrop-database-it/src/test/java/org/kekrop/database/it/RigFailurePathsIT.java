package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.KekropTestkitException;

/**
 * The failure paths of the rig against the live rig database: what {@link PostgresItExtension} and
 * {@link ItDatabaseSettings#open()} do when the database cannot be used.
 *
 * <p><b>How a failure is provoked, and why it touches no shared state.</b> Nothing is changed on the
 * server, in any database or role. The only thing replaced is the connection settings this JVM's
 * {@link ItDatabaseSettings} has cached, for the duration of one test and restored in a {@code finally}
 * block (a killed JVM loses nothing that outlives it):
 * <ul>
 *   <li><i>unreachable database</i>: settings pointing at a port nothing listens on, so every new
 *       connection fails at connect time;</li>
 *   <li><i>reset fails after connecting</i>: the rig's own URL plus the session-level startup option
 *       {@code default_transaction_read_only=on}, which applies to that connection only, so the connect
 *       succeeds and the schema reset is refused.</li>
 * </ul>
 * Assertions are on the exception type and its SQLState, never on server message text, which depends on
 * the server's language.
 *
 * <p>The extension is driven through its public callbacks with strict {@link Proxy} stand-ins for the
 * JUnit context types, which answer only what the extension is allowed to ask.
 */
class RigFailurePathsIT {

    /** SQLState 25006: read_only_sql_transaction. */
    private static final @NotNull String READ_ONLY_SQL_TRANSACTION = "25006";

    /** SQLState class 08: connection exception. */
    private static final @NotNull String CONNECTION_EXCEPTION_CLASS = "08";

    /** Settings naming a port nothing listens on (port 1 on the loopback interface). */
    private static final @NotNull ConnectionSettings UNREACHABLE =
            new ConnectionSettings("jdbc:postgresql://127.0.0.1:1/none", "nobody", "nothing");

    // Pins DATABASE-IT-FIXTURE-2
    @Test
    @DisplayName(
            "a reset that fails releases the borrowed connection and rethrows the original failure")
    void aFailedResetReleasesTheConnectionBeforeRethrowing() throws Exception {
        PostgresItExtension extension = new PostgresItExtension();
        StoreContext context = new StoreContext();
        ConnectionSettings rig = ItDatabaseSettings.resolve();
        ConnectionSettings readOnlySession =
                new ConnectionSettings(
                        rig.jdbcUrl()
                                + (rig.jdbcUrl().contains("?") ? "&" : "?")
                                + "options=-c%20default_transaction_read_only%3Don",
                        rig.user(),
                        rig.password());

        // More failures in a row than the pool has connections: a connection a failed beforeEach
        // left
        // borrowed would exhaust the pool, and the next borrow would then wait out its timeout and
        // fail with a KekropDatabaseException instead of the reset's own SQLException.
        withCachedSettings(
                readOnlySession,
                () -> {
                    for (int attempt = 0; attempt < ItDataSource.POOL_SIZE + 2; attempt++) {
                        assertThatThrownBy(() -> extension.beforeEach(context.context()))
                                .as(
                                        "the reset is the step that fails: the connection itself was borrowed")
                                .isInstanceOfSatisfying(
                                        SQLException.class,
                                        failure ->
                                                assertThat(failure.getSQLState())
                                                        .isEqualTo(READ_ONLY_SQL_TRANSACTION));
                    }
                });

        assertThat(context.content).as("nothing is left in the store for afterEach").isEmpty();
    }

    // Pins DATABASE-IT-FIXTURE-3
    @Test
    @DisplayName("only a java.sql.Connection parameter is supported")
    void onlyAConnectionParameterIsSupported() throws NoSuchMethodException {
        PostgresItExtension extension = new PostgresItExtension();

        assertThat(extension.supportsParameter(parameter(0), new StoreContext().context()))
                .isTrue();
        assertThat(extension.supportsParameter(parameter(1), new StoreContext().context()))
                .isFalse();
        assertThat(extension.supportsParameter(parameter(2), new StoreContext().context()))
                .isFalse();
    }

    // Pins DATABASE-IT-FIXTURE-3
    @Test
    @DisplayName(
            "with no connection in the store, resolving the parameter fails with an addressed message")
    void resolvingWithoutAConnectionInTheStoreIsAnAddressedFailure() throws NoSuchMethodException {
        PostgresItExtension extension = new PostgresItExtension();
        StoreContext context = new StoreContext();

        assertThatThrownBy(() -> extension.resolveParameter(parameter(0), context.context()))
                .isInstanceOf(ParameterResolutionException.class)
                .hasMessageContaining(
                        "PostgresItExtension.beforeEach did not populate the connection store");
    }

    // Pins DATABASE-IT-FIXTURE-4
    @Test
    @DisplayName(
            "an unreachable database fails beforeEach with the driver's SQLException, unchanged")
    void anUnreachableDatabaseFailsBeforeEachWithTheDriversSqlException() throws Exception {
        PostgresItExtension extension = new PostgresItExtension();
        StoreContext context = new StoreContext();

        withCachedSettings(
                UNREACHABLE,
                () ->
                        assertThatThrownBy(() -> extension.beforeEach(context.context()))
                                .isInstanceOfSatisfying(
                                        SQLException.class,
                                        failure ->
                                                assertThat(failure.getSQLState())
                                                        .startsWith(CONNECTION_EXCEPTION_CLASS))
                                .isNotInstanceOf(KekropTestkitException.class));

        assertThat(context.content).isEmpty();
    }

    // Pins DATABASE-IT-SETTINGS-7
    @Test
    @DisplayName(
            "open() on an unreachable database throws the driver's own SQLException, unwrapped")
    void openOnAnUnreachableDatabaseThrowsTheDriversSqlException() throws Exception {
        withCachedSettings(
                UNREACHABLE,
                () ->
                        assertThatThrownBy(ItDatabaseSettings::open)
                                .isInstanceOfSatisfying(
                                        SQLException.class,
                                        failure ->
                                                assertThat(failure.getSQLState())
                                                        .startsWith(CONNECTION_EXCEPTION_CLASS))
                                .isNotInstanceOf(KekropTestkitException.class));
    }

    /**
     * Runs {@code action} with {@link ItDatabaseSettings}' cached settings replaced by {@code replacement}
     * and puts the original back afterwards, whatever happens. The cache is in-JVM state only.
     */
    private static void withCachedSettings(
            @NotNull ConnectionSettings replacement, @NotNull Runnable action)
            throws ReflectiveOperationException {
        ConnectionSettings original = ItDatabaseSettings.resolve();
        Field cache = ItDatabaseSettings.class.getDeclaredField("cachedSettings");
        cache.setAccessible(true);
        synchronized (ItDatabaseSettings.class) {
            cache.set(null, replacement);
            try {
                action.run();
            } finally {
                cache.set(null, original);
            }
        }
    }

    /** Sample signature whose parameters stand in for what JUnit would hand the extension. */
    private interface Sample {

        void sample(Connection connection, String text, Integer number);
    }

    private static @NotNull ParameterContext parameter(int index) throws NoSuchMethodException {
        Method sample =
                Sample.class.getDeclaredMethod(
                        "sample", Connection.class, String.class, Integer.class);
        Parameter chosen = sample.getParameters()[index];
        return (ParameterContext)
                Proxy.newProxyInstance(
                        RigFailurePathsIT.class.getClassLoader(),
                        new Class<?>[] {ParameterContext.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getParameter" -> chosen;
                                    case "toString" -> "ParameterContext[" + index + "]";
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    "the extension must not call ParameterContext."
                                                            + method.getName()
                                                            + "()");
                                });
    }

    /** A strict {@link ExtensionContext} stand-in that answers only {@code getStore}, backed by one map. */
    private static final class StoreContext {

        private final @NotNull Map<Object, Object> content = new HashMap<>();

        private @NotNull ExtensionContext context() {
            ExtensionContext.Store store =
                    (ExtensionContext.Store)
                            Proxy.newProxyInstance(
                                    RigFailurePathsIT.class.getClassLoader(),
                                    new Class<?>[] {ExtensionContext.Store.class},
                                    (proxy, method, args) ->
                                            switch (method.getName()) {
                                                case "get" -> content.get(args[0]);
                                                case "remove" -> content.remove(args[0]);
                                                case "put" -> content.put(args[0], args[1]);
                                                case "toString" -> "RecordingStore";
                                                case "hashCode" -> System.identityHashCode(proxy);
                                                case "equals" -> proxy == args[0];
                                                default ->
                                                        throw new UnsupportedOperationException(
                                                                "the extension must not call ExtensionContext.Store."
                                                                        + method.getName()
                                                                        + "()");
                                            });
            return (ExtensionContext)
                    Proxy.newProxyInstance(
                            RigFailurePathsIT.class.getClassLoader(),
                            new Class<?>[] {ExtensionContext.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "getStore" -> store;
                                        case "toString" -> "StoreContext";
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "equals" -> proxy == args[0];
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        "the extension must not call ExtensionContext."
                                                                + method.getName()
                                                                + "()");
                                    });
        }
    }
}

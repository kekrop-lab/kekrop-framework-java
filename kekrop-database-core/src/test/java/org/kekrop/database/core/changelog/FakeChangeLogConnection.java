package org.kekrop.database.core.changelog;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-rolled {@link Connection} test double built on {@link Proxy} (precedent: {@code
 * org.kekrop.database.core.schema.FakeConnection}): tracks the autocommit/commit/rollback sequence
 * {@link ChangeLogRunner}'s own per-entry transaction boundary drives, AND executes {@link
 * ChangeLogEntry.RawStatement}'s own real {@code Statement.execute(String)} call — recording every SQL
 * text executed, and letting a test mark specific SQL texts to fail with a configured {@link
 * SQLException} (simulating a failing entry without a second, sealed-hierarchy-violating {@link
 * ChangeLogEntry} implementation — see that interface's own "Sealed hierarchy" Javadoc paragraph for why
 * {@link ChangeLogEntry.RawStatement} is the only kind a test may construct).
 */
final class FakeChangeLogConnection {

    private boolean autoCommit = true;

    /** Starts the connection in the given auto-commit mode (default {@code true}), so a test can observe the
     * runner restoring the connection's OWN original value rather than a hard-coded one. */
    void startWithAutoCommit(boolean initial) {
        this.autoCommit = initial;
    }

    private boolean closed;
    private final @NotNull List<@NotNull String> events = new ArrayList<>();
    private final @NotNull List<@NotNull String> executedSql = new ArrayList<>();
    private final @NotNull Set<@NotNull String> failingSql = new HashSet<>();
    private boolean failNextCommit;

    /** {@code "commit"}/{@code "rollback"}/{@code "autoCommit=<value>"}, in call order. */
    @NotNull
    List<@NotNull String> events() {
        return events;
    }

    /** Every SQL text passed to {@code Statement.execute(String)}, in call order. */
    @NotNull
    List<@NotNull String> executedSql() {
        return executedSql;
    }

    /** Makes every future {@code Statement.execute(sql)} call carrying this exact text throw {@code
     * failure} instead of succeeding. */
    void failSqlWith(@NotNull String sql) {
        failingSql.add(sql);
    }

    @NotNull
    Connection asConnection() {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getAutoCommit" -> autoCommit;
                                    case "setAutoCommit" -> {
                                        requireOpen("setAutoCommit");
                                        autoCommit = (boolean) args[0];
                                        events.add("autoCommit=" + autoCommit);
                                        yield null;
                                    }
                                    case "commit" -> {
                                        requireOpen("commit");
                                        if (failNextCommit) {
                                            failNextCommit = false;
                                            throw new SQLException("simulated commit failure");
                                        }
                                        events.add("commit");
                                        yield null;
                                    }
                                    case "rollback" -> {
                                        requireOpen("rollback");
                                        events.add("rollback");
                                        yield null;
                                    }
                                    case "createStatement" -> {
                                        requireOpen("createStatement");
                                        yield statement();
                                    }
                                    case "close" -> {
                                        closed = true;
                                        events.add("close");
                                        yield null;
                                    }
                                    case "isClosed" -> closed;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeChangeLogConnection";
                                    default -> defaultValueFor(method.getReturnType());
                                });
    }

    /** Real JDBC drivers throw {@link SQLException} from most {@link Connection} methods once the
     * connection is closed — this mirrors that so a {@link org.kekrop.database.SchemaChange} that closes
     * {@code connection} itself (in violation of its own "borrowed, not owned" contract) produces a
     * realistic downstream failure instead of the fake silently tolerating calls on a dead connection. */
    private void requireOpen(@NotNull String calledMethod) throws SQLException {
        if (closed) {
            throw new SQLException(
                    "FakeChangeLogConnection is closed, cannot call " + calledMethod);
        }
    }

    private @NotNull Statement statement() {
        return (Statement)
                Proxy.newProxyInstance(
                        Statement.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "execute" -> {
                                        String sql = (String) args[0];
                                        executedSql.add(sql);
                                        if (failingSql.contains(sql)) {
                                            throw new SQLException("simulated failure for: " + sql);
                                        }
                                        yield true;
                                    }
                                    case "close" -> null;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeStatement[changelog]";
                                    default -> defaultValueFor(method.getReturnType());
                                });
    }

    private static Object defaultValueFor(@NotNull Class<?> returnType) {
        if (!returnType.isPrimitive()) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == void.class) {
            return null;
        }
        return 0;
    }
}

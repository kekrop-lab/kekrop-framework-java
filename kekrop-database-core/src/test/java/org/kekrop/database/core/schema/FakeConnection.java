package org.kekrop.database.core.schema;

import java.lang.reflect.Proxy;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-rolled {@link Connection} test double built on {@link Proxy} (precedent: {@code
 * org.kekrop.database.core.crud.FakeConnection}, {@code org.kekrop.database.core.raw.FakeConnection}):
 * {@link Connection#createStatement()} returns a {@link Statement} whose {@code execute(String)} records
 * the SQL text into {@link #executedSql} — the connection {@link SchemaReconciler} renders and executes
 * DDL through. A statement queued with {@code addBatch(String)} is recorded the same way and runs, in
 * order, at {@code executeBatch()}, where the first failing one throws a {@link BatchUpdateException}
 * (cause: the failure, update counts: the statements before it), so the plan may be sent either way
 * ({@code DATABASE-CORE-RECONCILE-10}).
 */
final class FakeConnection {

    private final @NotNull List<@NotNull String> executedSql = new ArrayList<>();
    private final @NotNull List<@NotNull String> batch = new ArrayList<>();
    private boolean autoCommit = true;
    private int rollbacks;
    private int commits;
    private RuntimeException addBatchFailure;
    private RuntimeException executeBatchFailure;
    private @NotNull SqlOutcome outcome = sql -> true;

    /** How one {@code execute(String)} call behaves: succeed, or throw. */
    @FunctionalInterface
    interface SqlOutcome {
        boolean execute(@NotNull String sql) throws SQLException;
    }

    /** Every SQL text passed to {@code Statement.execute(String)} on this connection, in call order. */
    @NotNull
    List<@NotNull String> executedSql() {
        return executedSql;
    }

    /** Makes every subsequent {@code Statement.execute(String)} call fail with {@code failure}. */
    void failStatementsWith(@NotNull SQLException failure) {
        this.outcome =
                sql -> {
                    throw failure;
                };
    }

    /** Makes every {@code Statement.addBatch(String)} call throw {@code failure}, an unchecked exception. */
    void failAddBatchWith(@NotNull RuntimeException failure) {
        this.addBatchFailure = failure;
    }

    /** Makes {@code Statement.executeBatch()} throw {@code failure}, an unchecked exception. */
    void failExecuteBatchWith(@NotNull RuntimeException failure) {
        this.executeBatchFailure = failure;
    }

    /** The current auto-commit state of this connection (initially {@code true}). */
    boolean autoCommit() {
        return autoCommit;
    }

    /** How many times {@code Connection.rollback()} was called. */
    int rollbacks() {
        return rollbacks;
    }

    /** How many times {@code Connection.commit()} was called. */
    int commits() {
        return commits;
    }

    @NotNull
    Connection asConnection() {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "createStatement" -> statement();
                                    case "getAutoCommit" -> autoCommit;
                                    case "commit" -> {
                                        commits++;
                                        yield null;
                                    }
                                    case "rollback" -> {
                                        rollbacks++;
                                        yield null;
                                    }
                                    case "setAutoCommit" -> {
                                        autoCommit = (Boolean) args[0];
                                        yield null;
                                    }
                                    case "isClosed" -> false;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeConnection[schema]";
                                    default -> defaultValueFor(method.getReturnType());
                                });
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
                                        yield outcome.execute(sql);
                                    }
                                    case "addBatch" -> {
                                        if (addBatchFailure != null) {
                                            throw addBatchFailure;
                                        }
                                        String sql = (String) args[0];
                                        executedSql.add(sql);
                                        batch.add(sql);
                                        yield null;
                                    }
                                    case "executeBatch", "executeLargeBatch" -> {
                                        if (executeBatchFailure != null) {
                                            throw executeBatchFailure;
                                        }
                                        List<String> queued = new ArrayList<>(batch);
                                        batch.clear();
                                        int[] counts = new int[queued.size()];
                                        for (int i = 0; i < queued.size(); i++) {
                                            try {
                                                outcome.execute(queued.get(i));
                                            } catch (SQLException failure) {
                                                throw new BatchUpdateException(
                                                        failure.getMessage(),
                                                        Arrays.copyOf(counts, i),
                                                        failure);
                                            }
                                        }
                                        yield method.getReturnType() == long[].class
                                                ? new long[counts.length]
                                                : counts;
                                    }
                                    case "clearBatch" -> {
                                        batch.clear();
                                        yield null;
                                    }
                                    case "close" -> null;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeStatement[schema]";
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

package org.kekrop.database.core.connection;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-rolled, dependency-free {@link Connection} test double built on a {@link Proxy} (the same
 * mechanism {@link ConnectionPool} itself uses for its pooled-connection wrapper) — never a real JDBC
 * driver, since {@code kekrop-database-core} never depends on one ({@code
 * DATABASE-CORE-TESTING-1}), and never Mockito, since a {@link Connection} boundary this simple
 * is cheaper and more transparent as a real fake (precedent: {@code kekrop-engine}'s {@code
 * CapturingLog} idiom).
 *
 * <p>Every {@link Connection} method not explicitly tracked below returns a harmless default (Java's
 * zero value for primitives, {@code null} for references) and is otherwise a no-op.
 */
final class FakeConnection {

    private FakeConnection() {}

    static @NotNull Connection create(@NotNull State state) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            String name = method.getName();
                            switch (name) {
                                case "isValid":
                                    return state.valid;
                                case "isClosed":
                                    return state.closed;
                                case "close":
                                    state.closeCount.incrementAndGet();
                                    state.closed = true;
                                    state.calls.add("close");
                                    return null;
                                case "abort":
                                    state.abortCount.incrementAndGet();
                                    state.calls.add("abort");
                                    if (state.failOnAbort != null) {
                                        throw state.failOnAbort;
                                    }
                                    state.closed = true;
                                    return null;
                                case "commit":
                                    state.commitCount.incrementAndGet();
                                    state.calls.add("commit");
                                    if (state.failOnCommit != null) {
                                        throw state.failOnCommit;
                                    }
                                    return null;
                                case "rollback":
                                    state.rollbackCount.incrementAndGet();
                                    state.calls.add("rollback");
                                    if (state.failOnRollback != null) {
                                        throw state.failOnRollback;
                                    }
                                    return null;
                                case "setAutoCommit":
                                    boolean requestedAutoCommit = (boolean) args[0];
                                    state.calls.add("setAutoCommit(" + requestedAutoCommit + ")");
                                    // failOnSetAutoCommit fires only when switching to false
                                    // (restoring
                                    // auto-commit off), so a scenario can let the initial
                                    // enforce-auto-commit
                                    // switch (to true) succeed and fail only the later restore call
                                    // — the case
                                    // TransactionContext's restoreAutoCommitOffQuietly() guards
                                    // against.
                                    if (!requestedAutoCommit && state.failOnSetAutoCommit != null) {
                                        throw state.failOnSetAutoCommit;
                                    }
                                    state.autoCommit = requestedAutoCommit;
                                    return null;
                                case "getAutoCommit":
                                    return state.autoCommit;
                                case "equals":
                                    return proxy == args[0];
                                case "hashCode":
                                    return System.identityHashCode(proxy);
                                case "toString":
                                    return "FakeConnection";
                                default:
                                    return defaultValueFor(method.getReturnType());
                            }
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

    /** Mutable, per-connection call tracking — one instance per simulated physical connection. */
    static final class State {
        boolean valid = true;
        boolean closed = false;
        boolean autoCommit = true;
        final AtomicInteger commitCount = new AtomicInteger();
        final AtomicInteger rollbackCount = new AtomicInteger();
        final AtomicInteger closeCount = new AtomicInteger();
        final AtomicInteger abortCount = new AtomicInteger();
        final List<String> calls = new ArrayList<>();
        @org.jetbrains.annotations.Nullable SQLException failOnCommit;
        @org.jetbrains.annotations.Nullable SQLException failOnRollback;
        @org.jetbrains.annotations.Nullable SQLException failOnAbort;
        @org.jetbrains.annotations.Nullable SQLException failOnSetAutoCommit;
    }
}

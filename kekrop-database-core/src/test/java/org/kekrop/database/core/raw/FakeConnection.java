package org.kekrop.database.core.raw;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-rolled {@link Connection} test double built on {@link Proxy} (precedent: {@code
 * org.kekrop.database.core.crud.FakeConnection}), plus the {@link #dataSource(Script)} factory {@link
 * org.kekrop.database.core.connection.TransactionContext} needs.
 */
final class FakeConnection {

    private FakeConnection() {}

    static @NotNull Connection create(@NotNull Script script) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "prepareStatement" ->
                                            FakePreparedStatement.create((String) args[0], script);
                                    case "getAutoCommit", "isValid" -> true;
                                    case "isClosed" -> false;
                                    case "close" -> {
                                        script.events.add("connection.close");
                                        yield null;
                                    }
                                    case "commit" -> {
                                        script.events.add("connection.commit");
                                        yield null;
                                    }
                                    case "rollback" -> {
                                        script.events.add("connection.rollback");
                                        yield null;
                                    }
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeConnection";
                                    default -> defaultValueFor(method.getReturnType());
                                });
    }

    /**
     * The {@link DataSource} {@link org.kekrop.database.core.connection.TransactionContext} borrows
     * from, handing out one {@link #create(Script)} connection per {@code getConnection()} call, all
     * sharing the same {@link Script}. Each call is counted in {@link Script#connectionsIssued} and
     * logged as {@code "connection.open"} in {@link Script#events}, so a test can assert exactly how
     * many physical connections a scenario borrowed.
     */
    static @NotNull DataSource dataSource(@NotNull Script script) {
        return (DataSource)
                Proxy.newProxyInstance(
                        DataSource.class.getClassLoader(),
                        new Class<?>[] {DataSource.class},
                        (proxy, method, args) -> {
                            if ("getConnection".equals(method.getName())
                                    && (args == null || args.length == 0)) {
                                script.connectionsIssued++;
                                script.events.add("connection.open");
                                return create(script);
                            }
                            return defaultValueFor(method.getReturnType());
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

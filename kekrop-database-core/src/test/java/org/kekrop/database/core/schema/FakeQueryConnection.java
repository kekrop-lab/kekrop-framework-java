package org.kekrop.database.core.schema;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A hand-rolled {@link Connection} test double built on {@link Proxy} (precedent: {@link FakeConnection}
 * in this same package, which fakes {@code Statement.execute(String)} for DDL): this one fakes {@code
 * Statement.executeQuery(String)}, the shape {@link EnumColumnValidator}'s {@code SELECT DISTINCT}
 * queries run through. Each canned SQL text answers either a fixed row list (one column value per row,
 * read via {@code getString(1)}) or a canned {@link SQLException} — keyed by the exact SQL text, so a
 * test asserts precisely which column's query ran and what it returned.
 */
final class FakeQueryConnection {

    private final @NotNull List<@NotNull String> executedSql = new ArrayList<>();
    private final @NotNull Map<@NotNull String, @NotNull List<@Nullable String>> resultsBySql =
            new HashMap<>();
    private final @NotNull Map<@NotNull String, @NotNull SQLException> failuresBySql =
            new HashMap<>();

    /** Every SQL text passed to {@code Statement.executeQuery(String)} on this connection, in call order. */
    @NotNull
    List<@NotNull String> executedSql() {
        return executedSql;
    }

    /** Makes {@code executeQuery(sql)} return one row per element of {@code values}. */
    void respond(@NotNull String sql, @NotNull List<@Nullable String> values) {
        resultsBySql.put(sql, values);
    }

    /** Makes {@code executeQuery(sql)} throw {@code failure} instead of returning a result set. */
    void failOn(@NotNull String sql, @NotNull SQLException failure) {
        failuresBySql.put(sql, failure);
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
                                    case "isClosed" -> false;
                                    case "close" -> null;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeQueryConnection";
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
                                    case "executeQuery" -> {
                                        String sql = (String) args[0];
                                        executedSql.add(sql);
                                        SQLException failure = failuresBySql.get(sql);
                                        if (failure != null) {
                                            throw failure;
                                        }
                                        yield resultSet(resultsBySql.getOrDefault(sql, List.of()));
                                    }
                                    case "close" -> null;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeStatement[schema-query]";
                                    default -> defaultValueFor(method.getReturnType());
                                });
    }

    private static @NotNull ResultSet resultSet(@NotNull List<@Nullable String> values) {
        int[] cursor = {-1};
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "next" -> {
                                        cursor[0]++;
                                        yield cursor[0] < values.size();
                                    }
                                    case "getString" -> values.get(cursor[0]);
                                    case "close" -> null;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeResultSet[schema-query]";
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

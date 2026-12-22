package org.kekrop.database.core.crud;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A hand-rolled {@link ResultSet} test double built on {@link Proxy} (precedent: {@code
 * org.kekrop.database.core.connection.FakeConnection}): rows are supplied as a fixed list of
 * column-name-keyed maps, read via {@link ResultSet#next}/{@link ResultSet#getObject(String)}.
 * {@link ResultSet#getLong(int)} honors the 1-based column index against the row map's iteration
 * order (a {@link java.util.LinkedHashMap} caller decides that order — {@code CrudExecutor.count}'s
 * single-column reads and any deliberately order-sensitive scenario both rely on it); {@link
 * ResultSet#getLong(String)} reads by column label, unambiguous regardless of order
 * ({@code CrudExecutor.insert}'s generated-key read exercises this overload).
 */
final class FakeResultSet {

    private FakeResultSet() {}

    /**
     * @param script the shared {@link Script}; {@code close} logs {@code "resultSet.close"} into
     *               {@link Script#events} (adversarial coverage), so a test can assert the
     *               executor's try-with-resources closes this result set on both the success and the
     *               failure path (e.g. the {@code count}/{@code insert} "no row" fail-fasts thrown
     *               from inside the same try block).
     */
    static @NotNull ResultSet create(
            @NotNull List<Map<String, Object>> rows, @NotNull Script script) {
        int[] cursor = {-1};
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "next" -> {
                                        cursor[0]++;
                                        yield cursor[0] < rows.size();
                                    }
                                    case "getObject" -> rows.get(cursor[0]).get((String) args[0]);
                                    case "getLong" -> {
                                        Object value =
                                                (args[0] instanceof String label)
                                                        ? rows.get(cursor[0]).get(label)
                                                        : valueAt(
                                                                rows.get(cursor[0]), (int) args[0]);
                                        yield value == null ? 0L : ((Number) value).longValue();
                                    }
                                    case "wasNull" -> false;
                                    case "close" -> {
                                        script.events.add("resultSet.close");
                                        yield null;
                                    }
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeResultSet";
                                    default -> null;
                                });
    }

    /** The value at 1-based column {@code index}, in {@code row}'s iteration order. */
    private static @Nullable Object valueAt(@NotNull Map<String, Object> row, int index) {
        int i = 1;
        for (Object value : row.values()) {
            if (i == index) {
                return value;
            }
            i++;
        }
        throw new IllegalStateException("No column at index " + index + " in row " + row);
    }
}

package org.kekrop.database.core.raw;

import java.lang.reflect.Proxy;
import java.sql.ResultSetMetaData;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-rolled {@link ResultSetMetaData} test double built on {@link Proxy}: reports a fixed,
 * caller-supplied ordered list of column labels — {@link RawExecutor#query} reads {@code
 * getColumnCount()}/{@code getColumnLabel(int)} once per call to build every result row's column set.
 */
final class FakeResultSetMetaData {

    private FakeResultSetMetaData() {}

    static @NotNull ResultSetMetaData create(@NotNull List<String> columnLabels) {
        return (ResultSetMetaData)
                Proxy.newProxyInstance(
                        ResultSetMetaData.class.getClassLoader(),
                        new Class<?>[] {ResultSetMetaData.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getColumnCount" -> columnLabels.size();
                                    case "getColumnLabel" -> columnLabels.get((int) args[0] - 1);
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeResultSetMetaData";
                                    default -> 0;
                                });
    }
}

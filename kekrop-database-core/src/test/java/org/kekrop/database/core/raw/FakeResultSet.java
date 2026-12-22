package org.kekrop.database.core.raw;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-rolled {@link ResultSet} test double built on {@link Proxy} (precedent: {@code
 * org.kekrop.database.core.crud.FakeResultSet}): rows are supplied as a fixed list of
 * column-name-keyed maps ({@link Script#queryRows}), read via {@link ResultSet#next}, {@link
 * ResultSet#getObject(String)} (the path {@code EntityAccess.fromRow} implementations read through,
 * and {@link ResultSet#getObject(int)} (the path {@code RawExecutor.readRows} reads through,
 * positionally — see its Javadoc), plus {@link ResultSet#getMetaData} serving {@link
 * Script#resultColumns}.
 *
 * <p><b>{@code getObject(label)} on a label absent from the current row throws {@link SQLException}</b>
 * — mirroring a real JDBC driver's "column not found" failure — which is how the {@code queryAs}
 * "missing column" scenario (a partial result set fed to {@code EntityAccess.fromRow}) is exercised
 * without a real driver.
 *
 * <p><b>{@code getObject(index)} resolves the label at that 1-based position in {@link
 * Script#resultColumns}, then reads the row's value under that label.</b> Since the underlying row
 * storage is a {@link Map}, two positions sharing the same label (a deliberately duplicated
 * {@link Script#resultColumns} entry, e.g. simulating a joined {@code SELECT *} with a same-named
 * column on both sides) resolve to the very same stored value at both positions — the fake cannot hold
 * two physically distinct values under one map key, but it does not need to: the framework's
 * duplicate-label rejection happens in {@link KekropRow}'s constructor, before either value would ever
 * be told apart, so this is enough to exercise that fail-fast path without a real driver.
 */
final class FakeResultSet {

    private FakeResultSet() {}

    static @NotNull ResultSet create(@NotNull Script script) {
        int[] cursor = {-1};
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "next" -> {
                                        cursor[0]++;
                                        yield cursor[0] < script.queryRows.size();
                                    }
                                    case "getObject" -> {
                                        Map<String, Object> row = script.queryRows.get(cursor[0]);
                                        if (args[0] instanceof String label) {
                                            if (!row.containsKey(label)) {
                                                throw new SQLException(
                                                        "column \"" + label + "\" not found");
                                            }
                                            yield row.get(label);
                                        } else {
                                            int index = (int) args[0];
                                            if (index < 1 || index > script.resultColumns.size()) {
                                                throw new SQLException(
                                                        "column index " + index + " out of range");
                                            }
                                            yield row.get(script.resultColumns.get(index - 1));
                                        }
                                    }
                                    case "getMetaData" ->
                                            FakeResultSetMetaData.create(script.resultColumns);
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
}

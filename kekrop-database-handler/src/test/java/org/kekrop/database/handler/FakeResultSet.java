package org.kekrop.database.handler;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-rolled {@link ResultSet} test double built on {@link Proxy} (precedent: {@code
 * org.kekrop.database.core.crud.FakeResultSet} / {@code org.kekrop.database.core.connection.FakeConnection}):
 * one row, supplied as a column-name-keyed map, read by {@code java.sql.ResultSet#getObject(String)} —
 * the by-name read shape {@code EntityAccess.fromRow}'s Javadoc mandates, which
 * {@code kekropFromRow} must honor too. No mocking framework: a hand-written fake, per the
 * project testing contract (Mockito is reserved for infrastructure boundaries the project does not treat
 * JDBC as, given this established in-repo precedent).
 */
final class FakeResultSet {

    private FakeResultSet() {}

    /**
     * @param columns this row's values, keyed by column label (case as the caller supplies it — matching
     *                whatever case {@code kekropFromRow} is expected to request the column under)
     */
    static @NotNull ResultSet create(@NotNull Map<String, Object> columns) {
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getObject" -> columns.get((String) args[0]);
                                    case "wasNull" -> false;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeResultSet" + columns;
                                    default ->
                                            method.getReturnType() == boolean.class ? false : null;
                                });
    }
}

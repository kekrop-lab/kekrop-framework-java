package org.kekrop.database.core.raw;

import java.lang.reflect.Proxy;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A hand-rolled {@link PreparedStatement} test double built on {@link Proxy} (precedent: {@code
 * org.kekrop.database.core.crud.FakePreparedStatement}): captures the bound values in placeholder order
 * and the executed SQL text into the shared {@link Script}, and serves {@code executeQuery()} from the
 * rows {@link Script} was configured with.
 */
final class FakePreparedStatement {

    private FakePreparedStatement() {}

    static @NotNull PreparedStatement create(@NotNull String sql, @NotNull Script script) {
        List<Object> binds = new ArrayList<>();
        return (PreparedStatement)
                Proxy.newProxyInstance(
                        PreparedStatement.class.getClassLoader(),
                        new Class<?>[] {PreparedStatement.class},
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "setObject":
                                    {
                                        int index = (int) args[0];
                                        putBind(binds, index, args[1]);
                                        return null;
                                    }
                                case "setNull":
                                    {
                                        // RawExecutor.bindParams binds a null raw-lane parameter
                                        // via setNull, never
                                        // untyped setObject(index, null) — captured as a NullBind
                                        // marker
                                        // so a test can assert the exact java.sql.Types code used.
                                        int index = (int) args[0];
                                        int sqlType = (int) args[1];
                                        putBind(binds, index, new NullBind(sqlType));
                                        return null;
                                    }
                                case "executeUpdate":
                                    if (script.failOnExecuteUpdate != null) {
                                        throw script.failOnExecuteUpdate;
                                    }
                                    script.executedSql.add(sql);
                                    script.executedBinds.add(List.copyOf(binds));
                                    return script.updateCount;
                                case "executeQuery":
                                    if (script.failOnExecuteQuery != null) {
                                        throw script.failOnExecuteQuery;
                                    }
                                    script.executedSql.add(sql);
                                    script.executedBinds.add(List.copyOf(binds));
                                    return FakeResultSet.create(script);
                                case "close":
                                    script.events.add("preparedStatement.close");
                                    return null;
                                case "equals":
                                    return proxy == args[0];
                                case "hashCode":
                                    return System.identityHashCode(proxy);
                                case "toString":
                                    return "FakePreparedStatement[" + sql + "]";
                                default:
                                    return null;
                            }
                        });
    }

    /**
     * Records {@code value} at the 1-based JDBC parameter {@code index}, either appending (the next
     * consecutive slot) or overwriting an already-bound slot — same gap-rejecting contract as {@code
     * org.kekrop.database.core.crud.FakePreparedStatement#putBind}. {@code RawExecutor.bindParams} binds
     * every parameter in strict {@code 1..n} order with no skipped index, so a bare append is not a gap.
     */
    private static void putBind(@NotNull List<Object> binds, int index, @Nullable Object value) {
        if (index == binds.size() + 1) {
            binds.add(value);
        } else if (index >= 1 && index <= binds.size()) {
            binds.set(index - 1, value);
        } else {
            throw new IllegalStateException(
                    "FakePreparedStatement received parameter index "
                            + index
                            + " but only "
                            + binds.size()
                            + " slot(s) are bound so far; RawExecutor.bindParams binds every parameter in "
                            + "strict 1..n order with no skipped index.");
        }
    }
}

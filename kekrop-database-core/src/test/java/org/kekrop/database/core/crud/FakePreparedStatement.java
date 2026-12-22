package org.kekrop.database.core.crud;

import java.lang.reflect.Proxy;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A hand-rolled {@link PreparedStatement} test double built on {@link Proxy} (precedent: {@code
 * org.kekrop.database.core.connection.FakeConnection}): captures the bound values in placeholder order
 * and the executed SQL text into the shared {@link Script}, and serves {@code executeQuery()}/{@code
 * getGeneratedKeys()} from the rows {@link Script} was configured with.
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
                                        Object value = args[1];
                                        if (args.length == 3) {
                                            script.setObjectSqlTypes.add((int) args[2]);
                                        }
                                        putBind(binds, index, value);
                                        return null;
                                    }
                                case "setNull":
                                    {
                                        // The JDBC sql-type code (args[1]) is captured as a
                                        // NullBind marker, not
                                        // discarded — CrudExecutor.bindSlots now binds nullable
                                        // attributes via setNull
                                        // instead of untyped setObject(index, null), and a test
                                        // needs to assert exactly
                                        // which java.sql.Types code was chosen.
                                        int index = (int) args[0];
                                        int sqlType = (int) args[1];
                                        putBind(binds, index, new NullBind(sqlType));
                                        return null;
                                    }
                                case "setArray":
                                    {
                                        // CrudExecutor.bindSlots' BindSlot.WhereArray case binds
                                        // via setArray
                                        // instead of setObject — captured as an ArrayBind marker
                                        // (typeName + element
                                        // count), mirroring NullBind's own "marker record, not the
                                        // raw JDBC object"
                                        // idiom; the actual element VALUES are asserted via
                                        // Script.arrayCreations,
                                        // captured by FakeConnection.createArrayOf from the SAME
                                        // array.
                                        int index = (int) args[0];
                                        Array array = (Array) args[1];
                                        String typeName = array.getBaseTypeName();
                                        int elementCount = ((Object[]) array.getArray()).length;
                                        putBind(
                                                binds,
                                                index,
                                                new ArrayBind(typeName, elementCount));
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
                                    // Script#queryRowsSequence: a test that needs THIS call to
                                    // see a different row set than an earlier executeQuery() call
                                    // within the same
                                    // CrudExecutor call polls the next queued batch first, falling
                                    // back to the
                                    // single shared queryRows list once that queue is empty (the
                                    // pre-existing
                                    // behavior every other test still relies on).
                                    List<Map<String, Object>> rows =
                                            script.queryRowsSequence.isEmpty()
                                                    ? script.queryRows
                                                    : script.queryRowsSequence.poll();
                                    return FakeResultSet.create(rows, script);
                                case "getGeneratedKeys":
                                    return FakeResultSet.create(script.generatedKeyRows, script);
                                case "close":
                                    // Adversarial coverage: logged so a test can assert the
                                    // executor's
                                    // try-with-resources closes the statement on both the success
                                    // and the failure
                                    // path (e.g. a fail-fast KekropDatabaseException thrown from
                                    // inside the same
                                    // try block, or a JDBC-level failure via
                                    // failOnExecuteUpdate/failOnExecuteQuery
                                    // above).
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
     * consecutive slot) or overwriting an already-bound slot. {@code CrudExecutor.bindSlots} binds every
     * {@code ?} placeholder in strict {@code 1..n} order with no skipped index (see its Javadoc) — this is
     * the contract this fake enforces on the caller: an {@code index} that would leave a gap is rejected
     * here rather than silently padded with a bare {@code null} placeholder. That padding used to be one
     * source of a bare Java {@code null} in {@code binds}, now structurally impossible; the other —
     * {@code setObject(index, null)} appending at {@code index == binds.size + 1} — is not rejected here,
     * since a bare append is not a gap. {@code CrudExecutor.bindSlots} never takes that path (it always
     * binds a {@code null} attribute value via {@link PreparedStatement#setNull}, never untyped {@code
     * setObject}), so in practice every element captured from production code is either a real bound value
     * or a {@link NullBind} marker, and {@code binds} can be defensively copied with {@link List#copyOf} at
     * capture time — a bare {@code null} must never reach {@code List.copyOf}, since it throws {@link
     * NullPointerException} per its own contract on any {@code null} element.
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
                            + " slot(s) are bound so far; CrudExecutor.bindSlots binds every placeholder in "
                            + "strict 1..n order with no skipped index, so this index would leave a "
                            + "bare-null placeholder gap in binds — rejecting instead of padding it.");
        }
    }
}

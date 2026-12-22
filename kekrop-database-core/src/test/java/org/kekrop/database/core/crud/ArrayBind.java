package org.kekrop.database.core.crud;

import org.jetbrains.annotations.NotNull;

/**
 * An array parameter captured by {@link FakePreparedStatement#create} when the code under test calls
 * {@code setArray(index, array)} — stored in {@link Script#executedBinds} instead of the opaque
 * {@link java.sql.Array} double itself, so a test can assert exactly what {@code createArrayOf} type
 * name and element count were bound at that placeholder, the same "capture a marker record, not the raw
 * JDBC object" idiom {@link NullBind} already uses for {@code setNull}.
 *
 * @param typeName    the bound array's {@code getBaseTypeName}
 * @param elementCount the bound array's element count ({@code getArray} arity) — the element VALUES
 *                    themselves are asserted via {@link Script#arrayCreations} instead (the same object
 *                    {@link FakeConnection}'s {@code createArrayOf} already captured them), so this
 *                    record only needs to prove setArray was called with a matching array, not duplicate
 *                    the whole element list a second time
 */
record ArrayBind(@NotNull String typeName, int elementCount) {}

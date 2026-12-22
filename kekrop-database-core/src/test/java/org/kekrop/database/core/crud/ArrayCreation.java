package org.kekrop.database.core.crud;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * One {@code Connection.createArrayOf(typeName, elements)} call captured by {@link FakeConnection}
 * — the array-bind counterpart of {@link NullBind}: a test asserts against this record instead
 * of unwrapping the opaque {@link java.sql.Array} double {@link FakeSqlArray} actually returns, exactly
 * as {@link NullBind} lets a test assert a {@code setNull} call's SQL type without a bare Java
 * {@code null} in {@link Script#executedBinds}.
 *
 * @param typeName the {@code createArrayOf} type name passed
 * @param elements the array elements passed, in order
 */
record ArrayCreation(@NotNull String typeName, @NotNull List<@NotNull Object> elements) {}

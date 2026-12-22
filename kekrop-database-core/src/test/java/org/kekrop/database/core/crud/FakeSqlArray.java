package org.kekrop.database.core.crud;

import java.lang.reflect.Proxy;
import java.sql.Array;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-rolled {@link Array} test double built on {@link Proxy} (precedent: {@link FakeConnection},:
 * what {@link FakeConnection#create}'s {@code createArrayOf} case returns — a real object
 * assignable to {@link Array}, since the {@link Proxy} runtime throws a {@link ClassCastException} on a
 * returned object that is not actually an instance of the invoked method's own declared return type.
 * Never inspected by production code (which only ever passes the returned {@link Array} straight into
 * {@code PreparedStatement.setArray}) — a test asserts the underlying call instead, via {@link
 * FakeConnection}'s own {@link Script#arrayCreations} capture, never by calling back into this double.
 */
final class FakeSqlArray {

    private FakeSqlArray() {}

    static @NotNull Array create(@NotNull String typeName, @NotNull Object @NotNull [] elements) {
        return (Array)
                Proxy.newProxyInstance(
                        Array.class.getClassLoader(),
                        new Class<?>[] {Array.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getBaseTypeName" -> typeName;
                                    case "getArray" -> elements.clone();
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeSqlArray[" + typeName + "]";
                                    default -> null;
                                });
    }
}

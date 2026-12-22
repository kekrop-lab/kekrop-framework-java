package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;

// Pins DATABASE-CORE-VALUES-11, DATABASE-CORE-VALUES-10, DATABASE-CORE-VALUES-2, DATABASE-TYPE-21,
// DATABASE-TYPE-23.
/**
 * Coverage of {@link JdbcValues#bytes} — the reader a generated {@code kekropFromRow} calls for a {@code
 * BYTES} column: the array the driver delivered comes back as is, without a copy; a present {@code NULL}
 * is {@code null} and an empty value an empty array; any other actual type is the addressed type-mismatch
 * failure. Driven through a hand-rolled {@link ResultSet} {@link Proxy}, never a mocking framework.
 */
class JdbcValuesBytesTest {

    @Test
    @DisplayName("bytes() returns the very array the driver delivered, with no copy")
    void bytesReturnsTheDriversArrayWithoutACopy() throws Exception {
        byte[] stored = new byte[5 * 1024 * 1024];
        new Random(42).nextBytes(stored);

        byte[] read = JdbcValues.bytes(row(Map.of("payload", stored)), "payload");

        assertThat(read).isSameAs(stored);
    }

    @Test
    @DisplayName("bytes() returns null for a present NULL and an empty array for an empty value")
    void bytesDistinguishesNullFromEmpty() throws Exception {
        Map<String, Object> columns = new HashMap<>();
        columns.put("absent", null);
        columns.put("empty", new byte[0]);

        ResultSet row = row(columns);

        assertThat(JdbcValues.bytes(row, "absent")).isNull();
        assertThat(JdbcValues.bytes(row, "empty")).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("bytes() on a value of another type fails naming the column and the actual type")
    void bytesOnAnotherTypeFails() {
        try (ResultSet row = row(Map.of("payload", "not bytes"))) {
            assertThatThrownBy(() -> JdbcValues.bytes(row, "payload"))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("payload")
                    .hasMessageContaining("java.lang.String");
        } catch (SQLException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    @DisplayName(
            "copyBytes() returns a new array of equal content, an empty one for empty and null for null")
    void copyBytesCopiesAndIsNullSafe() {
        byte[] original = {1, 2, 3};

        byte[] copy = JdbcValues.copyBytes(original);
        original[0] = 9;

        assertThat(copy).containsExactly(1, 2, 3).isNotSameAs(original);
        assertThat(JdbcValues.copyBytes(new byte[0])).isNotNull().isEmpty();
        assertThat(JdbcValues.copyBytes(null)).isNull();
    }

    private static @NotNull ResultSet row(@NotNull Map<String, Object> columns) {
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
                                    case "toString" -> "BytesRow" + columns.keySet();
                                    default ->
                                            method.getReturnType() == boolean.class ? false : null;
                                });
    }
}

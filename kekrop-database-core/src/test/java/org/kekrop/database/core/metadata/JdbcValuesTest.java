package org.kekrop.database.core.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;

// Pins DATABASE-CORE-VALUES-1, DATABASE-CORE-VALUES-2, DATABASE-CORE-VALUES-3,
// DATABASE-CORE-VALUES-5.
/**
 * Happy-path coverage for {@link JdbcValues} — the Java-type-mapping reader a generated {@code
 * kekropFromRow} calls. Driven through a hand-rolled {@link ResultSet} {@link Proxy} test
 * double (precedent: {@code org.kekrop.database.core.raw.FakeResultSet}), never a mocking framework, per
 * the project testing contract.
 */
class JdbcValuesTest {

    @Test
    @DisplayName("string() reads a present column as-is, and null for a present-but-NULL column")
    void stringReadsPresentAndNullColumns() throws Exception {
        ResultSet row = fakeResultSet(Map.of("name", "Ada"));
        assertThat(JdbcValues.string(row, "name")).isEqualTo("Ada");

        ResultSet nullRow = fakeResultSetWithNullValue("name");
        assertThat(JdbcValues.string(nullRow, "name")).isNull();
    }

    @Test
    @DisplayName("integer()/longValue()/booleanValue()/decimal() read their Java types as-is")
    void numericAndBooleanTypesReadAsIs() throws Exception {
        ResultSet row =
                fakeResultSet(
                        Map.of(
                                "age",
                                33,
                                "score",
                                1_000_000L,
                                "active",
                                true,
                                "balance",
                                new BigDecimal("1234.56")));

        assertThat(JdbcValues.integer(row, "age")).isEqualTo(33);
        assertThat(JdbcValues.longValue(row, "score")).isEqualTo(1_000_000L);
        assertThat(JdbcValues.booleanValue(row, "active")).isEqualTo(true);
        assertThat(JdbcValues.decimal(row, "balance")).isEqualTo(new BigDecimal("1234.56"));
    }

    @Test
    @DisplayName(
            "instant() accepts an Instant as-is, and the JDBC 4.3 driver-native Timestamp/OffsetDateTime shapes")
    void instantAcceptsLogicalAndDriverNativeShapes() throws Exception {
        Instant now = Instant.parse("2026-07-28T10:15:30Z");

        assertThat(JdbcValues.instant(fakeResultSet(Map.of("createdAt", now)), "createdAt"))
                .isEqualTo(now);
        assertThat(
                        JdbcValues.instant(
                                fakeResultSet(Map.of("createdAt", Timestamp.from(now))),
                                "createdAt"))
                .isEqualTo(now);
        assertThat(
                        JdbcValues.instant(
                                fakeResultSet(
                                        Map.of(
                                                "createdAt",
                                                now.atOffset(java.time.ZoneOffset.UTC))),
                                "createdAt"))
                .isEqualTo(now);
        assertThat(JdbcValues.instant(fakeResultSetWithNullValue("createdAt"), "createdAt"))
                .isNull();
    }

    @Test
    @DisplayName(
            "date() accepts a LocalDate as-is, and the JDBC 4.3 driver-native java.sql.Date shape")
    void dateAcceptsLogicalAndDriverNativeShapes() throws Exception {
        LocalDate localDate = LocalDate.of(1990, 1, 2);

        assertThat(JdbcValues.date(fakeResultSet(Map.of("birthDate", localDate)), "birthDate"))
                .isEqualTo(localDate);
        assertThat(
                        JdbcValues.date(
                                fakeResultSet(Map.of("birthDate", Date.valueOf(localDate))),
                                "birthDate"))
                .isEqualTo(localDate);
        assertThat(JdbcValues.date(fakeResultSetWithNullValue("birthDate"), "birthDate")).isNull();
    }

    @Test
    @DisplayName(
            "a type mismatch fails fast with an addressed KekropDatabaseException, never a bare ClassCastException")
    void typeMismatchFailsFastAddressed() throws Exception {
        // try-with-resources: ResultSet extends AutoCloseable; the proxy's close() is a harmless
        // no-op
        // (see fakeResultSet's InvocationHandler), but the resource is still closed properly rather
        // than
        // left dangling (qodana AutoCloseableResource).
        try (ResultSet row = fakeResultSet(Map.of("age", "not-a-number"))) {
            assertThatThrownBy(() -> JdbcValues.integer(row, "age"))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("age")
                    .hasMessageContaining("java.lang.Integer");
        }
    }

    private enum SampleStatus {
        ACTIVE,
        DELETED
    }

    @Test
    @DisplayName(
            "enumValue() resolves a stored constant name against the target enum class, and returns "
                    + "null for a present-but-NULL column")
    void enumValueResolvesStoredNameAndReturnsNullForNullColumn() throws Exception {
        ResultSet row = fakeResultSet(Map.of("status", "ACTIVE"));
        assertThat(JdbcValues.enumValue(row, "status", SampleStatus.class))
                .isEqualTo(SampleStatus.ACTIVE);

        ResultSet nullRow = fakeResultSetWithNullValue("status");
        assertThat(JdbcValues.enumValue(nullRow, "status", SampleStatus.class)).isNull();
    }

    @Test
    @DisplayName(
            "enumValue() fails fast, addressed, on a stored value matching no known constant — never returns null, which would be indistinguishable from a genuinely NULL "
                    + "column")
    void enumValueFailsFastOnUnknownStoredValue() throws Exception {
        try (ResultSet row = fakeResultSet(Map.of("status", "RETIRED"))) {
            assertThatThrownBy(() -> JdbcValues.enumValue(row, "status", SampleStatus.class))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("status")
                    .hasMessageContaining("RETIRED")
                    .hasMessageContaining("ACTIVE")
                    .hasMessageContaining("DELETED");
        }
    }

    @Test
    @DisplayName("enumValue() fails fast, addressed, on a stored value that is not a String at all")
    void enumValueFailsFastOnNonStringStoredValue() throws Exception {
        try (ResultSet row = fakeResultSet(Map.of("status", 42))) {
            assertThatThrownBy(() -> JdbcValues.enumValue(row, "status", SampleStatus.class))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("status")
                    .hasMessageContaining("java.lang.String");
        }
    }

    // --- adversarial: instant/date are the two readers with a WIDER accepted
    // shape set (logical type + the JDBC 4.3 driver-native shape) than valueAs()'s single-type
    // check
    // above — their own type-mismatch branch (a value that is NEITHER shape) was unlinked by any
    // test.

    @Test
    @DisplayName(
            "instant() fails fast, addressed, on a value that is neither an Instant, a Timestamp nor "
                    + "an OffsetDateTime — e.g. a plain Long, which is none of the three accepted shapes")
    void instantTypeMismatchFailsFastAddressed() throws Exception {
        try (ResultSet row = fakeResultSet(Map.of("createdAt", 12345L))) {
            assertThatThrownBy(() -> JdbcValues.instant(row, "createdAt"))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("createdAt")
                    .hasMessageContaining("java.time.Instant")
                    .hasMessageContaining("java.lang.Long");
        }
    }

    @Test
    @DisplayName(
            "date() fails fast, addressed, on a value that is neither a LocalDate nor a java.sql.Date "
                    + "— e.g. a plain String, which is neither accepted shape")
    void dateTypeMismatchFailsFastAddressed() throws Exception {
        try (ResultSet row = fakeResultSet(Map.of("birthDate", "1990-01-02"))) {
            assertThatThrownBy(() -> JdbcValues.date(row, "birthDate"))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("birthDate")
                    .hasMessageContaining("java.time.LocalDate")
                    .hasMessageContaining("java.lang.String");
        }
    }

    // Pins DATABASE-CORE-VALUES-1, DATABASE-CORE-VALUES-2.
    @Test
    @DisplayName(
            "string() reads a non-String value of a JDBC OTHER column (a jsonb driver object) through "
                    + "getString")
    void stringReadsAnOtherTypedColumnThroughGetString() throws Exception {
        ResultSet row = otherAwareResultSet(Map.of("doc", new Object()), Types.OTHER, "{\"a\": 1}");

        assertThat(JdbcValues.string(row, "doc")).isEqualTo("{\"a\": 1}");
    }

    // Pins DATABASE-CORE-VALUES-2.
    @Test
    @DisplayName(
            "string() still fails fast, addressed, on a non-String value of a column that is not OTHER")
    void stringStillRejectsANonStringValueOfAnOrdinaryColumn() throws Exception {
        try (ResultSet row = otherAwareResultSet(Map.of("n", 7), Types.INTEGER, "7")) {
            assertThatThrownBy(() -> JdbcValues.string(row, "n"))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("'n'")
                    .hasMessageContaining("java.lang.Integer")
                    .hasMessageContaining("java.lang.String");
        }
    }

    /** A result set that also answers findColumn, getMetaData().getColumnType and getString. */
    @NotNull
    private static ResultSet otherAwareResultSet(
            @NotNull Map<String, Object> columns, int jdbcType, @NotNull String text) {
        ResultSetMetaData metaData =
                (ResultSetMetaData)
                        Proxy.newProxyInstance(
                                ResultSetMetaData.class.getClassLoader(),
                                new Class<?>[] {ResultSetMetaData.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "getColumnType" -> jdbcType;
                                            case "toString" -> "ResultSetMetaData test proxy";
                                            case "equals" -> proxy == args[0];
                                            case "hashCode" -> System.identityHashCode(proxy);
                                            default ->
                                                    method.getReturnType() == int.class ? 0 : null;
                                        });
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getObject" -> columns.get((String) args[0]);
                                    case "getString" -> text;
                                    case "toString" -> "ResultSet test proxy";
                                    case "findColumn" -> 1;
                                    case "getMetaData" -> metaData;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    default ->
                                            method.getReturnType() == boolean.class ? false : null;
                                });
    }

    @NotNull
    private static ResultSet fakeResultSet(@NotNull Map<String, Object> columns) {
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getObject" -> columns.get((String) args[0]);
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> "FakeResultSet" + columns;
                                    default ->
                                            method.getReturnType() == boolean.class ? false : null;
                                });
    }

    /** A single named column present in the row, but bound to {@code null} (case handled by {@link Map#of}). */
    @NotNull
    private static ResultSet fakeResultSetWithNullValue(@NotNull String column) {
        java.util.Map<String, Object> columns = new java.util.HashMap<>();
        columns.put(column, null);
        return fakeResultSet(columns);
    }
}

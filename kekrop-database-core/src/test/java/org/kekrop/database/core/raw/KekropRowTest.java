package org.kekrop.database.core.raw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;

// Pins DATABASE-CORE-RAW-8, DATABASE-CORE-RAW-9, DATABASE-CORE-RAW-10, DATABASE-CORE-RAW-11,
// DATABASE-CORE-RAW-12.
/**
 * Bucket-A contract oracle for {@link KekropRow}, pinning the contract:
 * case-insensitive by-name lookup, {@code NULL} vs. absent-column behavior, and the typed getters
 * mirroring the Java-type mapping.
 */
@DisplayName("KekropRow contract")
class KekropRowTest {

    private static final @NotNull List<@NotNull String> LABELS =
            List.of("Id", "Name", "Age", "Active", "Balance", "Created", "Birthday", "Deleted");

    private static @NotNull KekropRow row() {
        List<Object> values = new ArrayList<>();
        values.add(42L);
        values.add("Ada");
        values.add(36);
        values.add(true);
        values.add(new BigDecimal("19.99"));
        values.add(Instant.parse("2026-07-25T00:00:00Z"));
        values.add(LocalDate.of(1990, 1, 1));
        values.add(null); // present, but NULL
        return new KekropRow(LABELS, values);
    }

    /**
     * A row shaped exactly as {@code RawExecutor.readRows} actually produces it from a spec-conforming
     * driver: an untyped {@code ResultSet.getObject(label)} read of a {@code TIMESTAMP}/{@code DATE}
     * column hands back {@link Timestamp}/{@link java.sql.Date} (JDBC 4.3 §B.3), never {@code
     * java.time.Instant}/{@code java.time.LocalDate} directly.
     */
    private static @NotNull KekropRow driverRealisticRow() {
        List<String> labels = List.of("Id", "Created", "Birthday");
        List<Object> values = new ArrayList<>();
        values.add(42L);
        values.add(Timestamp.from(Instant.parse("2026-07-25T00:00:00Z")));
        values.add(Date.valueOf(LocalDate.of(1990, 1, 1)));
        return new KekropRow(labels, values);
    }

    @Test
    @DisplayName("typed getters read every mapped type correctly")
    void typedGettersReadEveryMappedType() {
        KekropRow row = row();

        assertThat(row.getLong("Id")).isEqualTo(42L);
        assertThat(row.getString("Name")).isEqualTo("Ada");
        assertThat(row.getInteger("Age")).isEqualTo(36);
        assertThat(row.getBoolean("Active")).isTrue();
        assertThat(row.getDecimal("Balance")).isEqualTo(new BigDecimal("19.99"));
        assertThat(row.getInstant("Created")).isEqualTo(Instant.parse("2026-07-25T00:00:00Z"));
        assertThat(row.getLocalDate("Birthday")).isEqualTo(LocalDate.of(1990, 1, 1));
    }

    @Test
    @DisplayName(
            "getInstant()/getLocalDate() convert the driver-native java.sql.Timestamp/java.sql.Date "
                    + "values a spec-conforming driver actually returns for TIMESTAMP/DATE columns (JDBC 4.3 "
                    + "§B.3) — not just an already-converted java.time.Instant/LocalDate")
    void dateTimeGettersConvertDriverNativeTypes() {
        KekropRow row = driverRealisticRow();

        assertThat(row.getInstant("Created")).isEqualTo(Instant.parse("2026-07-25T00:00:00Z"));
        assertThat(row.getLocalDate("Birthday")).isEqualTo(LocalDate.of(1990, 1, 1));
    }

    @Test
    @DisplayName("get(column) is the untyped, generic escape hatch")
    void genericGetReturnsRawValue() {
        KekropRow row = row();

        assertThat(row.get("Name")).isEqualTo("Ada");
        assertThat(row.get("Age")).isEqualTo(36);
    }

    @Test
    @DisplayName(
            "column-name lookup is case-insensitive, mirroring JDBC ResultSet by-name semantics")
    void lookupIsCaseInsensitive() {
        KekropRow row = row();

        assertThat(row.getString("name")).isEqualTo("Ada");
        assertThat(row.getString("NAME")).isEqualTo("Ada");
        assertThat(row.getString("nAmE")).isEqualTo("Ada");
    }

    @Test
    @DisplayName("a present-but-NULL column returns null from every getter, never a fail-fast")
    void presentButNullColumnReturnsNull() {
        KekropRow row = row();

        assertThat(row.getString("Deleted")).isNull();
        assertThat(row.get("Deleted")).isNull();
    }

    @Test
    @DisplayName(
            "asking for a column absent from the row fails fast, naming both the requested column "
                    + "and the columns actually present")
    void absentColumnFailsFast() {
        KekropRow row = row();

        assertThatThrownBy(() -> row.getString("nickname"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("nickname")
                .hasMessageContaining("Id")
                .hasMessageContaining("Name");
    }

    @Test
    @DisplayName("get(column) on an absent column also fails fast")
    void genericGetOnAbsentColumnFailsFast() {
        KekropRow row = row();

        assertThatThrownBy(() -> row.get("nickname")).isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("columnNames() reports every column in result-set order, in original case")
    void columnNamesReportsOriginalOrderAndCase() {
        KekropRow row = row();

        assertThat(row.columnNames())
                .containsExactly(
                        "Id", "Name", "Age", "Active", "Balance", "Created", "Birthday", "Deleted");
    }

    @Test
    @DisplayName(
            "a typed getter on a column whose actual value type does not match fails fast with an "
                    + "addressed KekropDatabaseException, naming the column, the requested type and the actual "
                    + "value's class — never a bare ClassCastException")
    void typedGetterOnMismatchedValueTypeFailsFastAddressed() {
        // "Age" holds an Integer, not the Long getLong() requests — a routine raw-lane outcome,
        // since
        // the actual Java type is determined by the driver/user SQL, not the framework.
        KekropRow row = row();

        assertThatThrownBy(() -> row.getLong("Age"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("Age")
                .hasMessageContaining("Integer")
                .hasMessageContaining("Long");
    }

    @Test
    @DisplayName(
            "getInstant()/getLocalDate() on a value that is neither the java.time type nor a "
                    + "driver-native equivalent fail fast, addressed, never a bare ClassCastException")
    void dateTimeGettersOnMismatchedValueTypeFailFastAddressed() {
        KekropRow row = row();

        assertThatThrownBy(() -> row.getInstant("Name"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("Name")
                .hasMessageContaining("Instant");
        assertThatThrownBy(() -> row.getLocalDate("Name"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("Name")
                .hasMessageContaining("LocalDate");
    }

    @Test
    @DisplayName(
            "two column labels colliding case-insensitively (e.g. \"ID\" and \"id\") fail the row "
                    + "fast at construction instead of silently discarding one value")
    void caseOnlyLabelCollisionFailsFast() {
        List<String> labels = List.of("ID", "id");
        List<Object> values = new ArrayList<>();
        values.add(1L);
        values.add(2L);

        assertThatThrownBy(() -> new KekropRow(labels, values))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id");
    }
}

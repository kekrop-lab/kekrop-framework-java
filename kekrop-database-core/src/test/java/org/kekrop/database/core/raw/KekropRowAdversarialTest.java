package org.kekrop.database.core.raw;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;

// Pins DATABASE-CORE-RAW-8, DATABASE-CORE-RAW-9, DATABASE-CORE-RAW-12.
/**
 * Adversarial edge-case coverage for {@link KekropRow}, companion to the Bucket-A
 * oracle {@link KekropRowTest}: the constructor's own size-invariant, a zero-column row, {@code null}
 * column-name arguments, an unaliased empty column label (the JDBC 4.3 §B.3 shape for a computed
 * column), an exact same-case duplicate label (the "typical joined {@code SELECT *}" case the class
 * Javadoc calls out, distinct from {@link KekropRowTest}'s case-only collision), and an all-{@code
 * NULL} row.
 */
@DisplayName("KekropRow adversarial edge cases")
class KekropRowAdversarialTest {

    @Test
    @DisplayName(
            "the constructor rejects a columnLabels/columnValues size mismatch — a "
                    + "framework-internal invariant of RawExecutor.readRows, never a user-facing condition")
    void constructorRejectsMismatchedSizes() {
        List<String> labels = List.of("id", "name");
        List<Object> values = new ArrayList<>();
        values.add(1L); // one value short of the two labels

        assertThatThrownBy(() -> new KekropRow(labels, values))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2")
                .hasMessageContaining("1");
    }

    @Test
    @DisplayName(
            "a row with zero columns reports an empty columnNames() and fails fast, addressed, on "
                    + "every lookup")
    void zeroColumnRowFailsFastOnEveryLookup() {
        KekropRow row = new KekropRow(List.of(), List.of());

        assertThat(row.columnNames()).isEmpty();
        assertThatThrownBy(() -> row.get("id"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id")
                .hasMessageContaining("[]");
    }

    @Test
    @DisplayName(
            "every getter rejects a null column name, never silently returning null or matching an "
                    + "arbitrary column")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void gettersRejectNullColumnName() {
        List<String> labels = List.of("id");
        List<Object> values = new ArrayList<>();
        values.add(1L);
        KekropRow row = new KekropRow(labels, values);

        assertThatThrownBy(() -> row.getString(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> row.getLong(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> row.get(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "a column with an empty label — the JDBC 4.3 §B.3 shape for a computed/expression "
                    + "column with no alias — is still addressable via its exact empty-string name")
    void emptyColumnLabelIsAddressableByItsExactName() {
        List<String> labels = List.of("id", "");
        List<Object> values = new ArrayList<>();
        values.add(1L);
        values.add(42);
        KekropRow row = new KekropRow(labels, values);

        assertThat(row.get("")).isEqualTo(42);
        assertThat(row.columnNames()).containsExactly("id", "");
    }

    @Test
    @DisplayName(
            "two columns sharing the exact same label (not just case) — a joined SELECT * where "
                    + "both sides carry the same-named column — fail fast at construction")
    void exactDuplicateLabelFailsFast() {
        List<String> labels = List.of("id", "id");
        List<Object> values = new ArrayList<>();
        values.add(1L);
        values.add(2L);

        assertThatThrownBy(() -> new KekropRow(labels, values))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("id");
    }

    @Test
    @DisplayName(
            "a row where every column is present but NULL returns null from every typed getter and "
                    + "the generic escape hatch, never a fail-fast")
    void allColumnsNullReturnsNullEverywhere() {
        List<String> labels = List.of("id", "name", "active");
        List<Object> values = new ArrayList<>();
        values.add(null);
        values.add(null);
        values.add(null);
        KekropRow row = new KekropRow(labels, values);

        assertThat(row.getLong("id")).isNull();
        assertThat(row.getString("name")).isNull();
        assertThat(row.getBoolean("active")).isNull();
        assertThat(row.get("id")).isNull();
    }
}

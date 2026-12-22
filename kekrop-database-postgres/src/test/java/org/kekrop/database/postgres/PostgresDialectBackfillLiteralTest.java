package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.schema.SchemaOperation;

/**
 * Pins the constant-fill literals of {@code PostgresDialect}: the rendering per logical type, the NUL
 * refusal and the types without a literal, through both callers ({@code BackfillColumn} and the
 * change-log {@code add-column} {@code Fill.Constant}). SQL-text level only.
 */
@DisplayName("PostgresDialect backfill literals")
class PostgresDialectBackfillLiteralTest {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static @NotNull AttributeMeta column(@NotNull String name, @NotNull ColumnType type) {
        return new AttributeMeta(name, type, type.supportsLength() ? 255 : -1, -1, -1, true, null);
    }

    private static @NotNull List<String> backfill(
            @NotNull AttributeMeta column, @NotNull Object value) {
        return DIALECT.ddl(new SchemaOperation.BackfillColumn("app_t", column, value));
    }

    private static @NotNull List<String> addColumn(
            @NotNull AttributeMeta column, @NotNull Object value) {
        return DIALECT.changeLogDdl(
                new ChangeLogOperation.AddColumn(
                        "app_t", column, new ChangeLogOperation.Fill.Constant(value)));
    }

    private static @NotNull String update(@NotNull String column, @NotNull String literal) {
        return "UPDATE app_t SET " + column + " = " + literal + " WHERE " + column + " IS NULL";
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(INT) renders the decimal integer without quotes")
    void backfillColumnRendersIntLiteral() {
        assertThat(backfill(column("age", ColumnType.INT), 42))
                .containsExactly(update("age", "42"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(INT) renders a negative integer without quotes")
    void backfillColumnRendersNegativeIntLiteral() {
        assertThat(backfill(column("age", ColumnType.INT), -7))
                .containsExactly(update("age", "-7"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(BOOL, true) renders TRUE")
    void backfillColumnRendersTrueLiteral() {
        assertThat(backfill(column("active", ColumnType.BOOL), true))
                .containsExactly(update("active", "TRUE"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(BOOL, false) renders FALSE")
    void backfillColumnRendersFalseLiteral() {
        assertThat(backfill(column("active", ColumnType.BOOL), false))
                .containsExactly(update("active", "FALSE"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(STRING) renders a single-quoted literal")
    void backfillColumnRendersStringLiteral() {
        assertThat(backfill(column("name", ColumnType.STRING), "seed"))
                .containsExactly(update("name", "E'seed'"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(STRING) doubles every single quote in the value")
    void backfillColumnDoublesSingleQuotesInStringLiteral() {
        assertThat(backfill(column("name", ColumnType.STRING), "O'Brien's"))
                .containsExactly(update("name", "E'O''Brien''s'"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(STRING) doubles every backslash in an E'...' literal")
    void backfillColumnDoublesBackslashInStringLiteral() {
        assertThat(backfill(column("name", ColumnType.STRING), "a\\b"))
                .containsExactly(update("name", "E'a\\\\b'"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName(
            "BackfillColumn(STRING) doubles a backslash and a quote together, and a trailing backslash "
                    + "cannot escape the closing quote")
    void backfillColumnDoublesBackslashAndQuoteTogetherInStringLiteral() {
        assertThat(backfill(column("name", ColumnType.STRING), "it's a\\b\\"))
                .containsExactly(update("name", "E'it''s a\\\\b\\\\'"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName(
            "BackfillColumn(TEXT) doubles every backslash and every quote in an E'...' literal")
    void backfillColumnDoublesBackslashAndQuoteInTextLiteral() {
        assertThat(backfill(column("notes", ColumnType.TEXT), "\\' x \\"))
                .containsExactly(update("notes", "E'\\\\'' x \\\\'"));
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("add-column Fill.Constant(STRING) doubles a backslash and a quote together")
    void addColumnConstantFillDoublesBackslashAndQuoteInStringLiteral() {
        assertThat(addColumn(column("name", ColumnType.STRING), "it's a\\b"))
                .contains(update("name", "E'it''s a\\\\b'"));
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("add-column Fill.Constant(TEXT) doubles every backslash")
    void addColumnConstantFillDoublesBackslashInTextLiteral() {
        assertThat(addColumn(column("notes", ColumnType.TEXT), "a\\b"))
                .contains(update("notes", "E'a\\\\b'"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(TEXT) renders a single-quoted literal")
    void backfillColumnRendersTextLiteral() {
        assertThat(backfill(column("notes", ColumnType.TEXT), "hello"))
                .containsExactly(update("notes", "E'hello'"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(TEXT) doubles every single quote in the value")
    void backfillColumnDoublesSingleQuotesInTextLiteral() {
        assertThat(backfill(column("notes", ColumnType.TEXT), "it's"))
                .containsExactly(update("notes", "E'it''s'"));
    }

    // Pins DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("BackfillColumn(UUID) renders the canonical lowercase form cast to uuid")
    void backfillColumnRendersUuidLiteral() {
        UUID id = UUID.fromString("0198A1B2-C3D4-7E5F-8A9B-0123456789AB");

        assertThat(backfill(column("public_id", ColumnType.UUID), id))
                .containsExactly(
                        update("public_id", "'0198a1b2-c3d4-7e5f-8a9b-0123456789ab'::uuid"));
    }

    // Pins DATABASE-POSTGRES-DDL-25.
    @Test
    @DisplayName("BackfillColumn(STRING) with a NUL in the value throws naming the column")
    void backfillColumnRefusesNulInStringValue() {
        AttributeMeta name = column("name", ColumnType.STRING);

        assertThatThrownBy(() -> backfill(name, "ab\0cd"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name")
                .hasMessageNotContaining("only LONG");
    }

    // Pins DATABASE-POSTGRES-DDL-25.
    @Test
    @DisplayName("BackfillColumn(TEXT) with a NUL in the value throws naming the column")
    void backfillColumnRefusesNulInTextValue() {
        AttributeMeta notes = column("notes", ColumnType.TEXT);

        assertThatThrownBy(() -> backfill(notes, "\0"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("notes")
                .hasMessageNotContaining("only LONG");
    }

    // Pins DATABASE-POSTGRES-DDL-26.
    @Test
    @DisplayName("BackfillColumn(DECIMAL) still throws naming the type and the column")
    void backfillColumnStillRefusesDecimal() {
        AttributeMeta price = new AttributeMeta("price", ColumnType.DECIMAL, -1, 10, 2, true, null);

        assertThatThrownBy(() -> backfill(price, new BigDecimal("1.50")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("DECIMAL")
                .hasMessageContaining("price");
    }

    // Pins DATABASE-POSTGRES-DDL-26.
    @Test
    @DisplayName(
            "BackfillColumn(JSONB) with a String value throws naming the type and the column, never "
                    + "rendered as a string literal")
    void backfillColumnRefusesJsonbStringValueExplicitly() {
        AttributeMeta payload = column("payload", ColumnType.JSONB);

        assertThatThrownBy(() -> backfill(payload, "{}"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("JSONB")
                .hasMessageContaining("payload");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName(
            "add-column Fill.Constant(INT) renders the add-nullable, backfill, SET NOT NULL sequence")
    void addColumnConstantFillRendersIntLiteral() {
        assertThat(addColumn(column("age", ColumnType.INT), 5))
                .containsExactly(
                        "ALTER TABLE app_t ADD COLUMN age integer",
                        update("age", "5"),
                        "ALTER TABLE app_t ALTER COLUMN age SET NOT NULL");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("add-column Fill.Constant(BOOL) renders TRUE and FALSE")
    void addColumnConstantFillRendersBoolLiteral() {
        assertThat(addColumn(column("active", ColumnType.BOOL), true))
                .contains(update("active", "TRUE"));
        assertThat(addColumn(column("active", ColumnType.BOOL), false))
                .contains(update("active", "FALSE"));
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("add-column Fill.Constant(STRING) renders a quoted literal with doubled quotes")
    void addColumnConstantFillRendersStringLiteral() {
        assertThat(addColumn(column("name", ColumnType.STRING), "it's"))
                .containsExactly(
                        "ALTER TABLE app_t ADD COLUMN name varchar(255)",
                        update("name", "E'it''s'"),
                        "ALTER TABLE app_t ALTER COLUMN name SET NOT NULL");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("add-column Fill.Constant(TEXT) renders a quoted literal with doubled quotes")
    void addColumnConstantFillRendersTextLiteral() {
        assertThat(addColumn(column("notes", ColumnType.TEXT), "it's"))
                .contains(update("notes", "E'it''s'"));
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-11.
    @Test
    @DisplayName("add-column Fill.Constant(UUID) renders the canonical form cast to uuid")
    void addColumnConstantFillRendersUuidLiteral() {
        UUID id = UUID.fromString("0198a1b2-c3d4-7e5f-8a9b-0123456789ab");

        assertThat(addColumn(column("public_id", ColumnType.UUID), id))
                .contains(update("public_id", "'0198a1b2-c3d4-7e5f-8a9b-0123456789ab'::uuid"));
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-10, DATABASE-POSTGRES-DDL-25.
    @Test
    @DisplayName("add-column Fill.Constant of a STRING value with a NUL throws naming the column")
    void addColumnConstantFillRefusesNulInStringValue() {
        AttributeMeta name = column("name", ColumnType.STRING);

        assertThatThrownBy(() -> addColumn(name, "a\0b"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name")
                .hasMessageNotContaining("only LONG");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-10, DATABASE-POSTGRES-DDL-25.
    @Test
    @DisplayName("add-column Fill.Constant of a TEXT value with a NUL throws naming the column")
    void addColumnConstantFillRefusesNulInTextValue() {
        AttributeMeta notes = column("notes", ColumnType.TEXT);

        assertThatThrownBy(() -> addColumn(notes, "a\0b"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("notes")
                .hasMessageNotContaining("only LONG");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-10, DATABASE-POSTGRES-DDL-26.
    @Test
    @DisplayName(
            "add-column Fill.Constant on a JSONB column with a String value throws naming the type "
                    + "and the column")
    void addColumnConstantFillRefusesJsonbStringValue() {
        AttributeMeta payload = column("payload", ColumnType.JSONB);

        assertThatThrownBy(() -> addColumn(payload, "{}"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("JSONB")
                .hasMessageContaining("payload");
    }
}

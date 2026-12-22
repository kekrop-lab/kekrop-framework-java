package org.kekrop.database.core.raw;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;

/**
 * A fully materialized, JDBC-detached copy of one raw-lane result row ({@code
 * DATABASE-CORE-RAW-8}) — the element type of {@link
 * org.kekrop.database.core.KekropDatabase#query}. Every value is read out of the driver's {@link
 * java.sql.ResultSet} once, at construction time, inside {@code query}'s own {@code
 * TransactionContext.withConnection} scope (the result set must be fully consumed before
 * the connection is returned to the pool) — a {@code KekropRow} then lives on independently of the
 * connection/statement/result set that produced it.
 *
 * <p>By-name lookup: {@code DATABASE-CORE-RAW-8}.
 *
 * <p>Typed getters: {@code DATABASE-CORE-RAW-8}, {@code DATABASE-CORE-RAW-11}.
 *
 * <p>Absent column ({@code DATABASE-CORE-RAW-9}): every getter, {@link #get} included, fails with a
 * {@link KekropDatabaseException} whose message names the requested column and lists the columns
 * actually present in this row.
 *
 * <p>Duplicate column labels: {@code DATABASE-CORE-RAW-12}.
 *
 * <p>Not modified after construction (the held driver values are returned as-is, so a mutable value
 * such as a {@link Timestamp} is shared, not copied). Every getter throws {@link
 * NullPointerException} for a {@code null} column name.
 */
public final class KekropRow {

    private final @NotNull Map<@NotNull String, @Nullable Object> valuesByNormalizedName;
    private final @NotNull List<@NotNull String> columnNames;

    /**
     * Builds a row from an already-read, ordered, index-aligned column-label/value snapshot (the shape
     * {@link RawExecutor} assembles off one {@link java.sql.ResultSet} row, read positionally so that
     * duplicate labels are preserved for this constructor to reject explicitly rather than silently
     * collapsing in an intermediate {@link Map}). Package-private: a {@code KekropRow} is never
     * constructed outside this package's own raw-lane machinery.
     *
     * @param columnLabels the row's column labels, in result-set order, original (non-normalized) case
     * @param columnValues the row's values, in the same order as {@code columnLabels}, index-aligned
     * @throws NullPointerException     if {@code columnLabels} or {@code columnValues} is {@code null}
     * @throws IllegalArgumentException if the two lists differ in size
     * @throws KekropDatabaseException  if two labels collide case-insensitively after normalization
     */
    KekropRow(
            @NotNull List<@NotNull String> columnLabels,
            @NotNull List<@Nullable Object> columnValues) {
        Objects.requireNonNull(columnLabels, "columnLabels");
        Objects.requireNonNull(columnValues, "columnValues");
        if (columnLabels.size() != columnValues.size()) {
            throw new IllegalArgumentException(
                    "columnLabels and columnValues must be the same size (got "
                            + columnLabels.size()
                            + " and "
                            + columnValues.size()
                            + ") — this is a framework-internal invariant of "
                            + "RawExecutor.readRows, never a user-facing condition.");
        }
        this.columnNames = List.copyOf(columnLabels);
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (int i = 0; i < columnLabels.size(); i++) {
            String label = columnLabels.get(i);
            String key = normalize(label);
            if (normalized.containsKey(key)) {
                throw new KekropDatabaseException(
                        "Column label '"
                                + label
                                + "' is duplicated (case-insensitively) in this result "
                                + "row — a KekropRow cannot address two columns under the same name. This is "
                                + "typical of a joined SELECT * where both sides carry a same-named column "
                                + "(e.g. 'id'); alias the duplicate in the SELECT list (e.g. 'o.id AS "
                                + "order_id, u.id AS user_id'). All column labels in this row: "
                                + columnNames
                                + ".");
            }
            normalized.put(key, columnValues.get(i));
        }
        this.valuesByNormalizedName = normalized;
    }

    /**
     * The {@code column}'s value as a {@link String}, or {@code null} if the column is present but
     * {@code NULL}.
     *
     * @param column the column label to read, matched case-insensitively
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws KekropDatabaseException if {@code column} is not present in this row, or if its value is
     *                                  present but not a {@link String}
     */
    public @Nullable String getString(@NotNull String column) {
        return valueAs(column, String.class);
    }

    /**
     * The {@code column}'s value as a {@link Long}, or {@code null} if the column is present but
     * {@code NULL}.
     *
     * @param column the column label to read, matched case-insensitively
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws KekropDatabaseException if {@code column} is not present in this row, or if its value is
     *                                  present but not a {@link Long}
     */
    public @Nullable Long getLong(@NotNull String column) {
        return valueAs(column, Long.class);
    }

    /**
     * The {@code column}'s value as an {@link Integer}, or {@code null} if the column is present but
     * {@code NULL}.
     *
     * @param column the column label to read, matched case-insensitively
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws KekropDatabaseException if {@code column} is not present in this row, or if its value is
     *                                  present but not an {@link Integer}
     */
    public @Nullable Integer getInteger(@NotNull String column) {
        return valueAs(column, Integer.class);
    }

    /**
     * The {@code column}'s value as a {@link Boolean}, or {@code null} if the column is present but
     * {@code NULL}.
     *
     * @param column the column label to read, matched case-insensitively
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws KekropDatabaseException if {@code column} is not present in this row, or if its value is
     *                                  present but not a {@link Boolean}
     */
    public @Nullable Boolean getBoolean(@NotNull String column) {
        return valueAs(column, Boolean.class);
    }

    /**
     * The {@code column}'s value as a {@link BigDecimal}, or {@code null} if the column is present but
     * {@code NULL}.
     *
     * @param column the column label to read, matched case-insensitively
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws KekropDatabaseException if {@code column} is not present in this row, or if its value is
     *                                  present but not a {@link BigDecimal}
     */
    public @Nullable BigDecimal getDecimal(@NotNull String column) {
        return valueAs(column, BigDecimal.class);
    }

    /**
     * The {@code column}'s value as an {@link Instant}, or {@code null} if the column is present but
     * {@code NULL}. Per JDBC 4.3 §B.3, an untyped {@code ResultSet.getObject(label)} read of a {@code
     * TIMESTAMP} column hands back a driver-native {@link Timestamp} (or, on some drivers, an {@link
     * OffsetDateTime}) — never a {@link java.time.Instant} directly — so both are accepted here and
     * converted; a genuine {@link Instant} value is returned as-is.
     *
     * @param column the column label to read, matched case-insensitively
     * @return the column's value as an {@link Instant}, or {@code null} for a present-but-{@code NULL}
     *         column
     * @throws KekropDatabaseException if {@code column} is not present in this row, or if its value is
     *                                  present but neither an {@link Instant}, a {@link Timestamp} nor an
     *                                  {@link OffsetDateTime}
     */
    public @Nullable Instant getInstant(@NotNull String column) {
        Object value = valueOf(column);
        return switch (value) {
            case null -> null;
            case Instant instant -> instant;
            case Timestamp timestamp -> timestamp.toInstant();
            case OffsetDateTime offsetDateTime -> offsetDateTime.toInstant();
            default -> throw typeMismatch(column, Instant.class, value);
        };
    }

    /**
     * The {@code column}'s value as a {@link LocalDate}, or {@code null} if the column is present but
     * {@code NULL}. Per JDBC 4.3 §B.3, an untyped {@code ResultSet.getObject(label)} read of a {@code
     * DATE} column hands back a driver-native {@link Date} — never a {@link java.time.LocalDate}
     * directly — so it is accepted here and converted; a genuine {@link LocalDate} value is returned
     * as-is.
     *
     * @param column the column label to read, matched case-insensitively
     * @return the column's value as a {@link LocalDate}, or {@code null} for a present-but-{@code NULL}
     *         column
     * @throws KekropDatabaseException if {@code column} is not present in this row, or if its value is
     *                                  present but neither a {@link LocalDate} nor a {@link Date}
     */
    public @Nullable LocalDate getLocalDate(@NotNull String column) {
        Object value = valueOf(column);
        return switch (value) {
            case null -> null;
            case LocalDate localDate -> localDate;
            case Date sqlDate -> sqlDate.toLocalDate();
            default -> throw typeMismatch(column, LocalDate.class, value);
        };
    }

    /**
     * The {@code column}'s raw value, untyped — the generic escape hatch for a driver-specific value
     * type none of the typed getters above cover.
     *
     * @param column the column label to read, matched case-insensitively
     * @return the column's raw value, or {@code null} for a present-but-{@code NULL} column
     * @throws KekropDatabaseException if {@code column} is not present in this row
     */
    public @Nullable Object get(@NotNull String column) {
        return valueOf(column);
    }

    /**
     * The names of every column present in this row, in result-set order, in their original
     * (non-normalized) case.
     *
     * @return every column's name, in result-set order
     */
    public @NotNull List<@NotNull String> columnNames() {
        return columnNames;
    }

    /**
     * {@code valueOf(column)}, addressed-cast to {@code type}: {@code null} passes through as {@code
     * null} (a present-but-{@code NULL} column, never a fail-fast); a present value whose runtime type
     * does not match {@code type} fails fast with an addressed {@link KekropDatabaseException} — the
     * raw lane's actual Java type is determined by the driver and the caller's own SQL, so a mismatch
     * (e.g. {@code getLong} on a {@code numeric} column a driver hands back as {@link BigDecimal}) is a
     * routine outcome, never a bare {@link ClassCastException}.
     */
    private <T> @Nullable T valueAs(@NotNull String column, @NotNull Class<T> type) {
        Object value = valueOf(column);
        if (value == null) {
            return null;
        }
        if (type.isInstance(value)) {
            return type.cast(value);
        }
        throw typeMismatch(column, type, value);
    }

    private static @NotNull KekropDatabaseException typeMismatch(
            @NotNull String column, @NotNull Class<?> expectedType, @NotNull Object actualValue) {
        return new KekropDatabaseException(
                "Column '"
                        + column
                        + "' holds a value of type "
                        + actualValue.getClass().getName()
                        + ", not the requested "
                        + expectedType.getName()
                        + " — use get(String) to read it "
                        + "as its actual driver-reported type instead.");
    }

    private @Nullable Object valueOf(@NotNull String column) {
        Objects.requireNonNull(column, "column");
        String key = normalize(column);
        if (!valuesByNormalizedName.containsKey(key)) {
            throw new KekropDatabaseException(
                    "Column '"
                            + column
                            + "' is not present in this row — available columns: "
                            + columnNames
                            + ".");
        }
        return valuesByNormalizedName.get(key);
    }

    private static @NotNull String normalize(@NotNull String column) {
        return column.toLowerCase(Locale.ROOT);
    }
}

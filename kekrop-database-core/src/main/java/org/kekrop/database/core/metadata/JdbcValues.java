package org.kekrop.database.core.metadata;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;

/**
 * The Java-type-mapping reader owned by core ({@code
 * DATABASE-CORE-VALUES-7}): a small, hand-written set of static helpers a generated {@code
 * kekropFromRow} calls directly, one per logical type — {@link #string}, {@link #integer}, {@link
 * #longValue}, {@link #booleanValue}, {@link #decimal}, {@link #instant}, {@link #date}, {@link #uuid},
 * {@link #enumValue}. Generated bodies stay dumb: a plain sequence of field assignments calling these helpers,
 * addressed by column name; every type-mapping decision (including the JDBC 4.3 driver-native shapes
 * below) lives here, once, rather than inside every generated {@code kekropFromRow}.
 *
 * <p><b>Reads live against a real {@link ResultSet} by column name</b> — {@link ResultSet#getObject(String)}
 * — mirroring the by-name read shape {@code EntityAccess#fromRow}'s contract mandates,
 * so a {@code queryAs}-fed result set (whose column order the framework never controls) is read
 * correctly regardless of order. Every helper declares {@code throws SQLException}, propagated verbatim
 * from the driver — no addressed wrapping here; the fixed {@code EntityAccess#fromRow} contract already
 * declares {@code throws SQLException} for exactly this reason, so a missing/erroring column surfaces
 * through the ordinary JDBC channel.
 *
 * <p><b>Type mapping mirrors the {@code KekropRow} rules.</b> A present-but-{@code NULL} column
 * returns {@code null} from every getter — {@code NULL} is a normal outcome, never a fail-fast. A value
 * whose actual runtime type does not match the requested logical type fails fast with an addressed {@link
 * KekropDatabaseException} naming the column, the requested type and the actual value's class, rather than
 * a bare {@link ClassCastException}; no numeric widening is implemented. {@link #instant} and {@link #date}
 * are the two exceptions to the strict-instance rule: per JDBC 4.3 §B.3, an untyped {@code
 * ResultSet.getObject(label)} read of a {@code TIMESTAMP}/{@code DATE} column hands back a driver-native
 * {@link Timestamp}/{@link OffsetDateTime} or {@link Date} — never {@link Instant}/{@link LocalDate}
 * directly — so both accept the driver-native shape and convert, in addition to accepting the logical type
 * itself as-is.
 */
public final class JdbcValues {

    private JdbcValues() {}

    /**
     * The {@code column}'s value as a {@link String} (backs {@code STRING}, {@code TEXT} and {@code JSONB}), or
     * {@code null} if the column is present but {@code NULL}.
     *
     * <p>A {@code JSONB} column reaches here as a driver-native object, not a {@link String}, with JDBC type
     * {@link Types#OTHER}. The check is on the JDBC type, not on the logical type, so any {@code OTHER}
     * column is read through {@link ResultSet#getString}: the driver's own text form is returned and no
     * driver class is named in this module ({@code DATABASE-CORE-VALUES-1}). Any other non-{@link String}
     * value is a mismatch ({@code DATABASE-CORE-VALUES-2}). The text is the database's normalized form, not
     * necessarily what was written ({@code DATABASE-TYPE-17}).
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but not a {@link String}
     */
    public static @Nullable String string(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        Object value = row.getObject(column);
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return text;
        }
        // A jsonb column (ColumnType.JSONB) comes back from the driver as its own object type
        // (PgJDBC:
        // PGobject), not a String, and its JDBC type is OTHER. The driver's own text form is the
        // JSON
        // text, read through the portable getString instead of naming a driver class here.
        if (row.getMetaData().getColumnType(row.findColumn(column)) == Types.OTHER) {
            return row.getString(column);
        }
        throw typeMismatch(column, String.class, value);
    }

    /**
     * The {@code column}'s value as an {@link Integer} ({@code INT}), or {@code null} if the column is
     * present but {@code NULL}.
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but not an {@link Integer}
     */
    public static @Nullable Integer integer(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        return valueAs(row, column, Integer.class);
    }

    /**
     * The {@code column}'s value as a {@link Long} ({@code LONG}), or {@code null} if the column is
     * present but {@code NULL}.
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but not a {@link Long}
     */
    public static @Nullable Long longValue(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        return valueAs(row, column, Long.class);
    }

    /**
     * The {@code column}'s value as a {@link Boolean} ({@code BOOL}), or {@code null} if the column is
     * present but {@code NULL}.
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but not a {@link Boolean}
     */
    public static @Nullable Boolean booleanValue(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        return valueAs(row, column, Boolean.class);
    }

    /**
     * The {@code column}'s value as a {@link BigDecimal} ({@code DECIMAL}), or {@code null} if the column
     * is present but {@code NULL}.
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's value, or {@code null} for a present-but-{@code NULL} column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but not a {@link BigDecimal}
     */
    public static @Nullable BigDecimal decimal(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        return valueAs(row, column, BigDecimal.class);
    }

    /**
     * The {@code column}'s value as an {@link Instant} ({@code TIMESTAMP}), or {@code null} if the column
     * is present but {@code NULL}. Accepts an {@link Instant} as-is, or the JDBC 4.3 §B.3 driver-native
     * {@link Timestamp}/{@link OffsetDateTime} shapes, converted via {@code toInstant()}.
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's value as an {@link Instant}, or {@code null} for a present-but-{@code NULL}
     *         column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but neither an {@link Instant}, a
     *                                 {@link Timestamp} nor an {@link OffsetDateTime}
     */
    public static @Nullable Instant instant(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        Object value = row.getObject(column);
        return switch (value) {
            case null -> null;
            case Instant instantValue -> instantValue;
            case Timestamp timestamp -> timestamp.toInstant();
            case OffsetDateTime offsetDateTime -> offsetDateTime.toInstant();
            default -> throw typeMismatch(column, Instant.class, value);
        };
    }

    /**
     * The {@code column}'s value as a {@link LocalDate} ({@code DATE}), or {@code null} if the column is
     * present but {@code NULL}. Accepts a {@link LocalDate} as-is, or the JDBC 4.3 §B.3 driver-native
     * {@link Date} shape, converted via {@code toLocalDate()}.
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's value as a {@link LocalDate}, or {@code null} for a present-but-{@code NULL}
     *         column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but neither a {@link LocalDate}
     *                                 nor a {@link Date}
     */
    public static @Nullable LocalDate date(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        Object value = row.getObject(column);
        return switch (value) {
            case null -> null;
            case LocalDate localDate -> localDate;
            case Date sqlDate -> sqlDate.toLocalDate();
            default -> throw typeMismatch(column, LocalDate.class, value);
        };
    }

    /**
     * The {@code column}'s value as a {@link UUID} ({@code UUID}), or {@code null} if the column is
     * present but {@code NULL}. Accepts only a {@link UUID} (what the driver returns for a {@code uuid}
     * column); any other runtime type fails with no conversion and no string parsing.
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's value as a {@link UUID}, or {@code null} for a present-but-{@code NULL} column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but not a {@link UUID}
     */
    public static @Nullable UUID uuid(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        Object value = row.getObject(column);
        return switch (value) {
            case null -> null;
            case UUID uuidValue -> uuidValue;
            default -> throw typeMismatch(column, UUID.class, value);
        };
    }

    /**
     * The {@code column}'s value resolved against {@code enumClass} ({@code ENUM}), or
     * {@code null} if the column is present but {@code NULL}. Reads the raw column as a {@link String}
     * (the physical storage form) and resolves it via {@link Enum#valueOf(Class, String)}; a stored
     * non-{@code NULL} value that matches none of {@code enumClass}'s constants fails fast with a {@link
     * KekropDatabaseException} naming the column, the offending value and the known constants. {@code
     * null} is deliberately never returned for that case: it would be indistinguishable from a genuinely
     * {@code NULL} column and would turn stored data corruption into a silent logic error downstream.
     *
     * @param <E>       the enum type
     * @param row       the result set to read, positioned on the row to read
     * @param column    the column label to read, by name
     * @param enumClass the target enum type to resolve the stored value against
     * @return the column's value resolved to an {@code enumClass} constant, or {@code null} for a
     *         present-but-{@code NULL} column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but not a {@link String}, or is a
     *                                 {@link String} matching none of {@code enumClass}'s constants
     */
    public static <E extends Enum<E>> @Nullable E enumValue(
            @NotNull ResultSet row, @NotNull String column, @NotNull Class<E> enumClass)
            throws SQLException {
        String stored = valueAs(row, column, String.class);
        if (stored == null) {
            return null;
        }
        try {
            return Enum.valueOf(enumClass, stored);
        } catch (IllegalArgumentException e) {
            throw new KekropDatabaseException(
                    "Column '"
                            + column
                            + "' holds value '"
                            + stored
                            + "', which is not a known constant "
                            + "of "
                            + enumClass.getName()
                            + ". Known constants: "
                            + Arrays.toString(enumClass.getEnumConstants())
                            + ".");
        }
    }

    /**
     * The {@code column}'s value as a {@code byte[]} ({@code BYTES}), or {@code null} if the column is
     * present but {@code NULL}. The array the driver delivered is returned as is, without a copy
     * ({@code DATABASE-TYPE-23}); an empty value is an empty array, never {@code null}. Any other actual
     * type is the addressed mismatch of {@code DATABASE-CORE-VALUES-2}.
     *
     * @param row    the result set to read from, positioned on the row to read
     * @param column the column label to read, by name
     * @return the column's array, or {@code null} for a present-but-{@code NULL} column
     * @throws SQLException if reading {@code column} from {@code row} fails at the driver level
     * @throws KekropDatabaseException if the column's value is present but not a {@code byte[]}
     */
    public static byte @Nullable [] bytes(@NotNull ResultSet row, @NotNull String column)
            throws SQLException {
        return valueAs(row, column, byte[].class);
    }

    /**
     * A copy of {@code value} in a new array, or {@code null} for {@code null}: what a generated snapshot
     * copy assigns for a {@code BYTES} attribute ({@code DATABASE-HANDLER-SNAPSHOT-11}), so a later
     * in-place change of the entity's array never reaches the snapshot.
     *
     * @param value the array to copy, or {@code null}
     * @return a new array of equal content, or {@code null}
     */
    public static byte @Nullable [] copyBytes(byte @Nullable [] value) {
        return value == null ? null : value.clone();
    }

    private static <T> @Nullable T valueAs(
            @NotNull ResultSet row, @NotNull String column, @NotNull Class<T> type)
            throws SQLException {
        Object value = row.getObject(column);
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
                        + ".");
    }
}

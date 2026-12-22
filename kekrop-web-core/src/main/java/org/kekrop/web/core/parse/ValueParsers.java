package org.kekrop.web.core.parse;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Parses a raw string value — taken from a path/query/header/cookie parameter — into one of this
 * framework's own accepted types ({@code WEB-CORE-PARSE-1}).
 *
 * <p><b>One entry point per accepted type — no runtime type switch, anywhere.</b> A route parameter's
 * target type is always known at build time (the route table {@code kekrop-web-handler} generates
 * knows every parameter's own declared type), so the generated dispatcher calls the one method
 * matching that type directly; nothing here ever branches on a {@code Class} argument to decide which
 * parsing rule to apply — {@link #parseEnum} and {@link #parseEnumList} take a {@code Class} only
 * because an enum's own concrete type cannot otherwise be reified, never to select a parsing strategy.
 * The accepted set, derived from the database feature's own logical types rather than invented:
 * {@code String} ({@link #parseString}), {@code int}/{@code Integer} ({@link #parseInt}),
 * {@code long}/{@code Long} ({@link #parseLong}), {@code boolean}/{@code Boolean}
 * ({@link #parseBoolean}), {@link BigDecimal} ({@link #parseBigDecimal}), {@link LocalDate}
 * ({@link #parseLocalDate}), {@link Instant} ({@link #parseInstant}), any enum ({@link #parseEnum}),
 * and a {@link List} of any of those, for a repeated query key (the {@code *List} methods).
 * {@code LocalDateTime} and {@code UUID} are deliberately not accepted types.
 *
 * <p><b>Dates are ISO-8601 and not configurable</b> ({@code WEB-TYPES-2}):
 * {@link #parseLocalDate} and {@link #parseInstant} accept exactly what
 * {@link LocalDate#parse(CharSequence)} / {@link Instant#parse(CharSequence)} accept, never a
 * configurable pattern.
 *
 * <p><b>A failed parse throws {@link KekropValueParseException}</b>, carrying the parameter's own name
 * and the expected type — never an unmapped {@code 500} and never a stack trace reaching the client:
 * that exception is {@code @StatusCode(400)}-mapped through its
 * {@link org.kekrop.web.KekropBadRequestException} base (a generated dispatcher validates first and
 * reports it to the client as a {@code 422} violation, or {@code 404} for a path value). A
 * {@code *List} method reports the same way,
 * through whichever single element actually failed to parse — the parameter name and expected type it
 * carries are exactly as informative as a scalar failure, without inventing a separate
 * {@code "List<...>"} type description.
 *
 * <p><b>A {@code null} argument is a programming error, not a bad value.</b> Every method rejects a
 * {@code null} parameter name, raw value or list (and, for the enum parsers, a {@code null} type) with a
 * {@link NullPointerException}, never with a {@link KekropValueParseException}.
 *
 * <p>Not instantiable — every member is static.
 */
public final class ValueParsers {

    private ValueParsers() {}

    // ---- scalar ----

    /**
     * Returns {@code rawValue} unchanged. {@code String} needs no parsing, but keeps its own entry
     * point so generated code calls this layer uniformly for every accepted type, never a bare
     * assignment for this one type and a parse call for the rest.
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @return {@code rawValue}, unchanged
     * @throws NullPointerException if {@code parameterName} or {@code rawValue} is {@code null}
     */
    public static @NotNull String parseString(
            @NotNull String parameterName, @NotNull String rawValue) {
        Objects.requireNonNull(parameterName, "parameterName");
        return Objects.requireNonNull(rawValue, "rawValue");
    }

    /**
     * Parses {@code rawValue} as an {@code int}.
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @return the parsed value
     * @throws KekropValueParseException if {@code rawValue} is not a valid {@code int}
     * @throws NullPointerException if {@code parameterName} or {@code rawValue} is {@code null}
     */
    public static int parseInt(@NotNull String parameterName, @NotNull String rawValue) {
        requireNonNullArgs(parameterName, rawValue);
        try {
            return Integer.parseInt(rawValue);
        } catch (NumberFormatException e) {
            throw new KekropValueParseException(parameterName, "int", rawValue, e);
        }
    }

    /**
     * Parses {@code rawValue} as a {@code long}.
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @return the parsed value
     * @throws KekropValueParseException if {@code rawValue} is not a valid {@code long}
     * @throws NullPointerException if {@code parameterName} or {@code rawValue} is {@code null}
     */
    public static long parseLong(@NotNull String parameterName, @NotNull String rawValue) {
        requireNonNullArgs(parameterName, rawValue);
        try {
            return Long.parseLong(rawValue);
        } catch (NumberFormatException e) {
            throw new KekropValueParseException(parameterName, "long", rawValue, e);
        }
    }

    /**
     * Parses {@code rawValue} as a {@code boolean} — exactly {@code "true"}/{@code "false"},
     * case-insensitive; no other literal (e.g. {@code "1"}/{@code "0"}, {@code "yes"}/{@code "no"}) is
     * accepted.
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @return the parsed value
     * @throws KekropValueParseException if {@code rawValue} is neither {@code "true"} nor {@code "false"}
     * @throws NullPointerException if {@code parameterName} or {@code rawValue} is {@code null}
     */
    public static boolean parseBoolean(@NotNull String parameterName, @NotNull String rawValue) {
        requireNonNullArgs(parameterName, rawValue);
        if (rawValue.equalsIgnoreCase("true")) {
            return true;
        }
        if (rawValue.equalsIgnoreCase("false")) {
            return false;
        }
        throw new KekropValueParseException(parameterName, "boolean", rawValue);
    }

    /**
     * Parses {@code rawValue} as a {@link BigDecimal}.
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @return the parsed value, never {@code null}
     * @throws KekropValueParseException if {@code rawValue} is not a valid {@link BigDecimal} literal
     * @throws NullPointerException if {@code parameterName} or {@code rawValue} is {@code null}
     */
    public static @NotNull BigDecimal parseBigDecimal(
            @NotNull String parameterName, @NotNull String rawValue) {
        requireNonNullArgs(parameterName, rawValue);
        try {
            return new BigDecimal(rawValue);
        } catch (NumberFormatException e) {
            throw new KekropValueParseException(parameterName, "BigDecimal", rawValue, e);
        }
    }

    /**
     * Parses {@code rawValue} as an ISO-8601 {@link LocalDate} (e.g. {@code "2024-01-31"}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @return the parsed value, never {@code null}
     * @throws KekropValueParseException if {@code rawValue} is not a valid ISO-8601 local date
     * @throws NullPointerException if {@code parameterName} or {@code rawValue} is {@code null}
     */
    public static @NotNull LocalDate parseLocalDate(
            @NotNull String parameterName, @NotNull String rawValue) {
        requireNonNullArgs(parameterName, rawValue);
        try {
            return LocalDate.parse(rawValue);
        } catch (DateTimeParseException e) {
            throw new KekropValueParseException(parameterName, "LocalDate", rawValue, e);
        }
    }

    /**
     * Parses {@code rawValue} as an ISO-8601 {@link Instant} (e.g. {@code "2024-01-31T10:15:30Z"}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @return the parsed value, never {@code null}
     * @throws KekropValueParseException if {@code rawValue} is not a valid ISO-8601 instant
     * @throws NullPointerException if {@code parameterName} or {@code rawValue} is {@code null}
     */
    public static @NotNull Instant parseInstant(
            @NotNull String parameterName, @NotNull String rawValue) {
        requireNonNullArgs(parameterName, rawValue);
        try {
            return Instant.parse(rawValue);
        } catch (DateTimeParseException e) {
            throw new KekropValueParseException(parameterName, "Instant", rawValue, e);
        }
    }

    /**
     * Parses {@code rawValue} as a constant of the enum {@code type}, by exact (case-sensitive) name —
     * the same "not a human input field" reasoning {@link #parseLocalDate}/{@link #parseInstant}
     * already apply to dates: a URL is a machine address, so a value must match a declared constant's
     * own name exactly, never a case-insensitive guess.
     *
     * @param <E>           the enum type
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @param type          the enum class to parse against, never {@code null}
     * @return the matching enum constant, never {@code null}
     * @throws KekropValueParseException if {@code rawValue} names no constant of {@code type}; the
     *                                   exception is {@link KekropValueParseException.Reason#UNKNOWN_VALUE}
     *                                   and lists every constant name in declaration order as its
     *                                   {@link KekropValueParseException#allowedValues() allowed values}
     * @throws NullPointerException if {@code parameterName}, {@code rawValue} or {@code type} is {@code null}
     */
    public static <E extends Enum<E>> @NotNull E parseEnum(
            @NotNull String parameterName, @NotNull String rawValue, @NotNull Class<E> type) {
        requireNonNullArgs(parameterName, rawValue);
        Objects.requireNonNull(type, "type");
        try {
            return Enum.valueOf(type, rawValue);
        } catch (IllegalArgumentException e) {
            // Constant names come out in declaration order (Class#getEnumConstants), which is the
            // order
            // a response lists them in.
            List<String> allowed = new ArrayList<>();
            for (E constant : type.getEnumConstants()) {
                allowed.add(constant.name());
            }
            throw KekropValueParseException.unknownValue(
                    parameterName, type.getSimpleName(), rawValue, allowed, e);
        }
    }

    /**
     * The by-code counterpart of {@link #parseEnum}: matches {@code rawValue} exactly (case-sensitive)
     * against {@code codes}, so a constant's Java name that differs from its code is not accepted.
     *
     * <p>Why the codes are an argument: the generated code passes them in declaration order, as the build
     * read them from each constant's {@code @Code} (or its name without one), so no reflection runs at
     * request time.
     *
     * @param <E>           the enum type
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValue      the raw value, never {@code null}
     * @param type          the enum class to parse against, never {@code null}
     * @param codes         the code of every constant of {@code type}, in declaration order, never
     *                      {@code null} and never containing a {@code null}; not copied, not modified
     * @return the matching enum constant, never {@code null}
     * @throws KekropValueParseException if {@code rawValue} equals no code; the exception is
     *                                   {@link KekropValueParseException.Reason#UNKNOWN_VALUE} and lists
     *                                   {@code codes} in order as its
     *                                   {@link KekropValueParseException#allowedValues() allowed values}
     * @throws IllegalArgumentException  if {@code codes} has a different length than {@code type} has
     *                                   constants, or contains a {@code null} (a programming error of the
     *                                   caller, not a bad request: WEB-CORE-PARSE-11)
     * @throws NullPointerException      if {@code parameterName}, {@code rawValue}, {@code type} or
     *                                   {@code codes} is {@code null}
     */
    public static <E extends Enum<E>> @NotNull E parseEnumByCode(
            @NotNull String parameterName,
            @NotNull String rawValue,
            @NotNull Class<E> type,
            String @NotNull [] codes) {
        requireNonNullArgs(parameterName, rawValue);
        Objects.requireNonNull(type, "type");
        return matchByCode(parameterName, rawValue, type, requireCodesFit(type, codes), codes);
    }

    // Match loop only: the caller has already validated codes against constants (once per request,
    // not per
    // list element).
    private static <E extends Enum<E>> @NotNull E matchByCode(
            @NotNull String parameterName,
            @NotNull String rawValue,
            @NotNull Class<E> type,
            E @NotNull [] constants,
            String @NotNull [] codes) {
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equals(rawValue)) {
                return constants[i];
            }
        }
        throw KekropValueParseException.unknownValue(
                parameterName, type.getSimpleName(), rawValue, List.of(codes), null);
    }

    private static <E extends Enum<E>> E @NotNull [] requireCodesFit(
            @NotNull Class<E> type, String @NotNull [] codes) {
        Objects.requireNonNull(codes, "codes");
        E[] constants = type.getEnumConstants();
        if (codes.length != constants.length) {
            throw new IllegalArgumentException(
                    "codes has "
                            + codes.length
                            + " entries but enum "
                            + type.getName()
                            + " has "
                            + constants.length
                            + " constants (WEB-CORE-PARSE-11).");
        }
        for (String code : codes) {
            if (code == null) {
                throw new IllegalArgumentException(
                        "codes for enum "
                                + type.getName()
                                + " contains a null (WEB-CORE-PARSE-11).");
            }
        }
        return constants;
    }

    // ---- List<T> (repeated query keys) ----

    /**
     * Parses every entry of {@code rawValues} as a {@code String} (see {@link #parseString}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @return the parsed values, in the same order, never {@code null}
     * @throws NullPointerException if {@code parameterName} or {@code rawValues} is {@code null},
     *                                  or {@code rawValues} holds a {@code null} entry
     */
    public static @NotNull List<String> parseStringList(
            @NotNull String parameterName, @NotNull List<String> rawValues) {
        Objects.requireNonNull(parameterName, "parameterName");
        List<String> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(parseString(parameterName, raw));
        }
        return result;
    }

    /**
     * Parses every entry of {@code rawValues} as an {@code int} (see {@link #parseInt}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @return the parsed values, in the same order, never {@code null}
     * @throws KekropValueParseException if any entry is not a valid {@code int}
     * @throws NullPointerException if {@code parameterName} or {@code rawValues} is {@code null},
     *                                  or {@code rawValues} holds a {@code null} entry
     */
    public static @NotNull List<Integer> parseIntList(
            @NotNull String parameterName, @NotNull List<String> rawValues) {
        Objects.requireNonNull(parameterName, "parameterName");
        List<Integer> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(parseInt(parameterName, raw));
        }
        return result;
    }

    /**
     * Parses every entry of {@code rawValues} as a {@code long} (see {@link #parseLong}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @return the parsed values, in the same order, never {@code null}
     * @throws KekropValueParseException if any entry is not a valid {@code long}
     * @throws NullPointerException if {@code parameterName} or {@code rawValues} is {@code null},
     *                                  or {@code rawValues} holds a {@code null} entry
     */
    public static @NotNull List<Long> parseLongList(
            @NotNull String parameterName, @NotNull List<String> rawValues) {
        Objects.requireNonNull(parameterName, "parameterName");
        List<Long> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(parseLong(parameterName, raw));
        }
        return result;
    }

    /**
     * Parses every entry of {@code rawValues} as a {@code boolean} (see {@link #parseBoolean}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @return the parsed values, in the same order, never {@code null}
     * @throws KekropValueParseException if any entry is neither {@code "true"} nor {@code "false"}
     * @throws NullPointerException if {@code parameterName} or {@code rawValues} is {@code null},
     *                                  or {@code rawValues} holds a {@code null} entry
     */
    public static @NotNull List<Boolean> parseBooleanList(
            @NotNull String parameterName, @NotNull List<String> rawValues) {
        Objects.requireNonNull(parameterName, "parameterName");
        List<Boolean> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(parseBoolean(parameterName, raw));
        }
        return result;
    }

    /**
     * Parses every entry of {@code rawValues} as a {@link BigDecimal} (see {@link #parseBigDecimal}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @return the parsed values, in the same order, never {@code null}
     * @throws KekropValueParseException if any entry is not a valid {@link BigDecimal} literal
     * @throws NullPointerException if {@code parameterName} or {@code rawValues} is {@code null},
     *                                  or {@code rawValues} holds a {@code null} entry
     */
    public static @NotNull List<BigDecimal> parseBigDecimalList(
            @NotNull String parameterName, @NotNull List<String> rawValues) {
        Objects.requireNonNull(parameterName, "parameterName");
        List<BigDecimal> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(parseBigDecimal(parameterName, raw));
        }
        return result;
    }

    /**
     * Parses every entry of {@code rawValues} as an ISO-8601 {@link LocalDate} (see
     * {@link #parseLocalDate}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @return the parsed values, in the same order, never {@code null}
     * @throws KekropValueParseException if any entry is not a valid ISO-8601 local date
     * @throws NullPointerException if {@code parameterName} or {@code rawValues} is {@code null},
     *                                  or {@code rawValues} holds a {@code null} entry
     */
    public static @NotNull List<LocalDate> parseLocalDateList(
            @NotNull String parameterName, @NotNull List<String> rawValues) {
        Objects.requireNonNull(parameterName, "parameterName");
        List<LocalDate> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(parseLocalDate(parameterName, raw));
        }
        return result;
    }

    /**
     * Parses every entry of {@code rawValues} as an ISO-8601 {@link Instant} (see
     * {@link #parseInstant}).
     *
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @return the parsed values, in the same order, never {@code null}
     * @throws KekropValueParseException if any entry is not a valid ISO-8601 instant
     * @throws NullPointerException if {@code parameterName} or {@code rawValues} is {@code null},
     *                                  or {@code rawValues} holds a {@code null} entry
     */
    public static @NotNull List<Instant> parseInstantList(
            @NotNull String parameterName, @NotNull List<String> rawValues) {
        Objects.requireNonNull(parameterName, "parameterName");
        List<Instant> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(parseInstant(parameterName, raw));
        }
        return result;
    }

    /**
     * Parses every entry of {@code rawValues} as a constant of the enum {@code type} (see
     * {@link #parseEnum}).
     *
     * @param <E>           the enum type
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @param type          the enum class to parse against, never {@code null}
     * @return the parsed values, in the same order, never {@code null}
     * @throws KekropValueParseException if any entry names no constant of {@code type}; reported as for
     *                                   {@link #parseEnum}, for the first entry that fails
     * @throws NullPointerException if {@code parameterName}, {@code rawValues} or {@code type} is {@code null},
     *                                  or {@code rawValues} holds a {@code null} entry
     */
    public static <E extends Enum<E>> @NotNull List<E> parseEnumList(
            @NotNull String parameterName,
            @NotNull List<String> rawValues,
            @NotNull Class<E> type) {
        Objects.requireNonNull(parameterName, "parameterName");
        Objects.requireNonNull(type, "type");
        List<E> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(parseEnum(parameterName, raw, type));
        }
        return result;
    }

    /**
     * Parses every entry of {@code rawValues} as a constant of the enum {@code type}, by code (see
     * {@link #parseEnumByCode}). The code array is checked once, up front and not per entry, so a bad array
     * never hides behind an empty request.
     *
     * @param <E>           the enum type
     * @param parameterName the parameter's own name, never {@code null}
     * @param rawValues     the raw values, never {@code null} and never containing a {@code null} entry
     * @param type          the enum class to parse against, never {@code null}
     * @param codes         the code of every constant of {@code type}, in declaration order, never
     *                      {@code null} and never containing a {@code null}
     * @return the parsed values, in the same order, never {@code null}
     * @throws KekropValueParseException if any entry equals no code; reported as for
     *                                   {@link #parseEnumByCode}, for the first entry that fails
     * @throws IllegalArgumentException  if {@code codes} does not fit {@code type} (see
     *                                   {@link #parseEnumByCode}), even when {@code rawValues} is empty
     * @throws NullPointerException      if {@code parameterName}, {@code rawValues}, {@code type} or
     *                                   {@code codes} is {@code null}, or {@code rawValues} holds a
     *                                   {@code null} entry
     */
    public static <E extends Enum<E>> @NotNull List<E> parseEnumListByCode(
            @NotNull String parameterName,
            @NotNull List<String> rawValues,
            @NotNull Class<E> type,
            String @NotNull [] codes) {
        Objects.requireNonNull(parameterName, "parameterName");
        Objects.requireNonNull(type, "type");
        E[] constants = requireCodesFit(type, codes);
        List<E> result = new ArrayList<>();
        for (String raw : requireNonNullList(rawValues)) {
            result.add(
                    matchByCode(
                            parameterName,
                            Objects.requireNonNull(raw, "rawValue"),
                            type,
                            constants,
                            codes));
        }
        return result;
    }

    private static void requireNonNullArgs(
            @NotNull String parameterName, @NotNull String rawValue) {
        Objects.requireNonNull(parameterName, "parameterName");
        Objects.requireNonNull(rawValue, "rawValue");
    }

    private static @NotNull List<String> requireNonNullList(@NotNull List<String> rawValues) {
        return Objects.requireNonNull(rawValues, "rawValues");
    }
}

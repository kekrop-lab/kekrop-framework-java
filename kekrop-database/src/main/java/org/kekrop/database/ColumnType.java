package org.kekrop.database;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The closed set of Kekrop logical database types.
 *
 * <p>Annotations in this framework speak only these logical types, never a raw SQL/DDL fragment
 * ({@code DATABASE-TYPE-1}); a foreign key is not a member of this set
 * ({@code DATABASE-TYPE-2}). This enum is the single source of truth for the two queryable contracts
 * every logical type carries:
 * <ul>
 *     <li><b>parameter applicability</b> — which type parameter(s) it accepts ({@link #parameterKind}:
 *     none, {@code length}, or {@code precision}/{@code scale}), including the framework's own defaults
 *     ({@link #defaultLength}, {@link #defaultPrecision}, {@link #defaultScale});</li>
 *     <li><b>Java-type correspondence</b> — the strict 1:1 table of standard Java types it accepts on
 *     an entity field ({@link #javaTypes}, {@link #accepts(Class)}). There are no custom framework
 *     value types: entity fields use standard Java types only. The sole exception is {@link #ENUM},
 *     whose accepted set is open by construction (any {@link Enum} type, including a
 *     constant carrying a constant-specific class body) — see that constant's own Javadoc.</li>
 * </ul>
 *
 * <p>Extension of this set is additive-only: a new logical type is added as a new constant, never by
 * repurposing an existing one. Checking a Java field's declared type against {@link #accepts(Class)},
 * or an inapplicable parameter against {@link #parameterKind}, is {@code kekrop-database-handler}'s
 * build-time validation concern — this type only records the contract those checks enforce.
 */
public enum ColumnType {

    /** Variable-length text with an explicit {@code length} parameter (framework default 255). */
    STRING(ParameterKind.LENGTH, 255, -1, -1, String.class),

    /** Unbounded text; no {@code length} parameter. */
    TEXT(ParameterKind.NONE, -1, -1, -1, String.class),

    /** 32-bit signed integer. */
    INT(ParameterKind.NONE, -1, -1, -1, int.class, Integer.class),

    /** 64-bit signed integer. */
    LONG(ParameterKind.NONE, -1, -1, -1, long.class, Long.class),

    /** Boolean truth value. */
    BOOL(ParameterKind.NONE, -1, -1, -1, boolean.class, Boolean.class),

    /**
     * Fixed-point decimal with {@code precision}/{@code scale} parameters (framework defaults 19/4).
     */
    DECIMAL(ParameterKind.PRECISION_SCALE, -1, 19, 4, BigDecimal.class),

    /**
     * A moment in time ({@link Instant}); no zone-less wall-clock variant in v1. Physical storage
     * (e.g. PostgreSQL {@code timestamptz}) is the dialect's concern, not this logical type's.
     */
    TIMESTAMP(ParameterKind.NONE, -1, -1, -1, Instant.class),

    /** A calendar date without a time-of-day component ({@link LocalDate}). */
    DATE(ParameterKind.NONE, -1, -1, -1, LocalDate.class),

    /**
     * An enum-valued attribute, stored as {@code varchar(length)} — byte-for-byte the
     * same physical rendering as {@link #STRING} (framework default length 255, same {@link
     * ParameterKind#LENGTH} parameter shape): no database-level enum type, no {@code CHECK} constraint,
     * so adding a Java enum constant moves no DDL. Storage is the value's own {@link Enum#name()}, never
     * {@link Enum#ordinal()} — the read/write conversion is the handler-generated
     * codegen's job, not this type's.
     *
     * <p><b>The accepted Java-type set is open, unlike every other constant here.</b> Any type that is
     * (or extends) {@link Enum} is accepted — including a constant-specific anonymous subclass a
     * per-constant class body produces (e.g. {@code enum Op { PLUS { ... }; }}) — {@link #accepts(Class)}
     * special-cases this constant rather than consulting a fixed {@link #javaTypes} list, which would
     * have to enumerate every possible enum type to stay honest and cannot. {@link #javaTypes}
     * therefore returns an empty list for {@code ENUM} — see that method's own Javadoc.
     */
    ENUM(ParameterKind.LENGTH, 255, -1, -1),

    /**
     * A JSON document held as a Java {@link String} ({@code DATABASE-TYPE-15}); no type parameter.
     * Callers get no framework-side JSON parsing or validation: the database decides validity, and the
     * text read back may differ from the text written while being the same JSON value
     * ({@code DATABASE-TYPE-17}). Querying it is {@link KekropCondition}'s JSON-aware field methods.
     */
    JSONB(ParameterKind.NONE, -1, -1, -1, String.class),

    /**
     * A universally unique identifier held as a {@link java.util.UUID}; no type parameter, and
     * {@link java.util.UUID} is its only accepted Java type, in both directions
     * ({@code DATABASE-TYPE-18}). The value travels as a {@link java.util.UUID} end to end — the framework
     * never parses or formats UUID text ({@code DATABASE-TYPE-19}); the physical storage type is the
     * dialect's concern.
     */
    UUID(ParameterKind.NONE, -1, -1, -1, java.util.UUID.class),

    /**
     * A binary value held as a {@code byte[]} ({@code DATABASE-TYPE-21}), written and read whole; the
     * physical storage type is the dialect's concern (PostgreSQL {@code bytea}). Its {@code length}
     * parameter is the optional maximum size in <b>bytes</b>, default {@code -1} meaning no limit
     * ({@code DATABASE-TYPE-22}); it renders no DDL and is checked by the framework on every write. The
     * entity keeps the caller's array itself, with no copy ({@code DATABASE-TYPE-23}). A {@code BYTES}
     * attribute cannot be indexed, made unique, referenced, sorted by or filtered on.
     */
    BYTES(ParameterKind.LENGTH, -1, -1, -1, byte[].class);

    private final ParameterKind parameterKind;
    private final int defaultLength;
    private final int defaultPrecision;
    private final int defaultScale;
    private final List<Class<?>> javaTypes;

    ColumnType(
            @NotNull ParameterKind parameterKind,
            int defaultLength,
            int defaultPrecision,
            int defaultScale,
            @NotNull Class<?> @NotNull ... javaTypes) {
        this.parameterKind = parameterKind;
        this.defaultLength = defaultLength;
        this.defaultPrecision = defaultPrecision;
        this.defaultScale = defaultScale;
        this.javaTypes = List.of(javaTypes);
    }

    /**
     * The parameter shape this logical type accepts.
     *
     * @return this type's parameter shape
     */
    public @NotNull ParameterKind parameterKind() {
        return parameterKind;
    }

    /**
     * Whether this type accepts a {@code length} parameter.
     *
     * @return {@code true} if this type's {@link #parameterKind()} is {@link ParameterKind#LENGTH}
     */
    public boolean supportsLength() {
        return parameterKind == ParameterKind.LENGTH;
    }

    /**
     * Whether this type accepts {@code precision}/{@code scale} parameters.
     *
     * @return {@code true} if this type's {@link #parameterKind()} is {@link ParameterKind#PRECISION_SCALE}
     */
    public boolean supportsPrecisionScale() {
        return parameterKind == ParameterKind.PRECISION_SCALE;
    }

    /**
     * The framework's default {@code length}, for a type where {@link #supportsLength} is
     * {@code true} (currently {@link #STRING} and {@link #ENUM}, both default 255, and
     * {@link #BYTES}, default {@code -1}, meaning no size limit).
     *
     * @return the default {@code length}
     * @throws KekropDatabaseException if this type does not accept a {@code length} parameter
     */
    public int defaultLength() {
        if (!supportsLength()) {
            throw new KekropDatabaseException(
                    "ColumnType."
                            + name()
                            + " does not accept a 'length' parameter (parameterKind="
                            + parameterKind
                            + "); calling defaultLength() on it is a contract violation");
        }
        return defaultLength;
    }

    /**
     * The framework's default {@code precision}, for a type where {@link #supportsPrecisionScale()} is
     * {@code true} (currently only {@link #DECIMAL}, default 19).
     *
     * @return the default {@code precision}
     * @throws KekropDatabaseException if this type does not accept {@code precision}/{@code scale}
     */
    public int defaultPrecision() {
        if (!supportsPrecisionScale()) {
            throw new KekropDatabaseException(
                    "ColumnType."
                            + name()
                            + " does not accept 'precision'/'scale' parameters (parameterKind="
                            + parameterKind
                            + "); calling defaultPrecision() on it is a contract violation");
        }
        return defaultPrecision;
    }

    /**
     * The framework's default {@code scale}, for a type where {@link #supportsPrecisionScale()} is
     * {@code true} (currently only {@link #DECIMAL}, default 4).
     *
     * @return the default {@code scale}
     * @throws KekropDatabaseException if this type does not accept {@code precision}/{@code scale}
     */
    public int defaultScale() {
        if (!supportsPrecisionScale()) {
            throw new KekropDatabaseException(
                    "ColumnType."
                            + name()
                            + " does not accept 'precision'/'scale' parameters (parameterKind="
                            + parameterKind
                            + "); calling defaultScale() on it is a contract violation");
        }
        return defaultScale;
    }

    /**
     * The standard Java types this logical type accepts on an entity field, in the strict 1:1
     * correspondence fixed by the type-system contract. Immutable, never empty for every constant
     * <b>except {@link #ENUM}</b>, whose accepted set is open (any {@link Enum} type)
     * and therefore not enumerable as a fixed list — {@code ENUM.javaTypes} returns an empty list
     * rather than a misleading partial one; use {@link #accepts(Class)} to test a candidate type instead.
     * Primitive and boxed variants of the same conceptual type (e.g. {@code int}/{@code Integer}) are
     * both listed where applicable.
     *
     * @return the accepted Java types, in the order declared, or an empty list for {@link #ENUM}
     */
    public @NotNull List<@NotNull Class<?>> javaTypes() {
        return javaTypes;
    }

    /**
     * Whether {@code javaType} is one of this logical type's accepted Java types — for every constant
     * except {@link #ENUM}, a lookup against {@link #javaTypes}. {@link #ENUM} special-cases this
     * check instead: {@code javaType} is accepted iff it is (or extends) {@link Enum}
     * — {@link Enum#getDeclaringClass}'s own erasure — since the accepted set is open by construction
     * and {@link #javaTypes} cannot enumerate it.
     *
     * <p><b>Deliberately {@code Enum.class.isAssignableFrom(javaType)}, never the narrower {@code
     * javaType.isEnum}.</b> A constant-specific class body (e.g. {@code enum
     * Op { PLUS { ... }; }}, a legitimate, common Java shape for overriding a method per constant) makes
     * {@code getClass} on that ONE constant return a compiler-synthesized anonymous subclass of the
     * enum — a real class the JLS permits, but one {@link Class#isEnum} answers {@code false} for by
     * its own contract ("was not declared as an enum in the source code"), even though the value
     * genuinely {@code instanceof Enum}. The narrower check would silently reject exactly this
     * constant's value at both live call sites that gate on this method — {@code
     * WhereResolver.checkValueType} (a {@code field("status").eq(Op.PLUS)}-shaped call) and {@code
     * SchemaOperation.BackfillColumn}'s compact constructor — for a field the framework must otherwise
     * treat as an ordinary, valid {@code ENUM} attribute. {@code isAssignableFrom} accepts both the
     * ordinary case (the enum class itself, whose superclass chain includes {@link Enum} directly) and a
     * per-constant anonymous subclass (whose immediate superclass is the enum class, itself a subtype of
     * {@link Enum}), with no separate branch needed for either shape.
     *
     * @param javaType the Java type to check; never {@code null}
     * @return {@code true} if {@code javaType} is one of this logical type's {@link #javaTypes}, or,
     *         for {@link #ENUM}, if {@code javaType} is (or extends) {@link Enum}
     * @throws NullPointerException if {@code javaType} is {@code null}
     */
    public boolean accepts(@NotNull Class<?> javaType) {
        Objects.requireNonNull(javaType, "javaType");
        if (this == ENUM) {
            return Enum.class.isAssignableFrom(javaType);
        }
        return javaTypes.contains(javaType);
    }

    /**
     * Parameter shape a {@link ColumnType} may carry ({@code DATABASE-TYPE-1}):
     * each logical type accepts at most one kind of parameter.
     */
    public enum ParameterKind {
        /** No type parameter. */
        NONE,
        /** A single {@code length} parameter (character count; a byte count for {@link #BYTES}). */
        LENGTH,
        /** A {@code precision}/{@code scale} parameter pair. */
        PRECISION_SCALE
    }
}

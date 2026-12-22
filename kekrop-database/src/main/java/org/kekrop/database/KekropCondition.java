package org.kekrop.database;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The where-filter condition tree ({@code DATABASE-CONDITION-1}): a public, immutable,
 * sealed AST built exclusively through the static factories below and the {@link Field} leaf-builder.
 *
 * <p><b>Grouping IS the tree's nesting.</b> Composition is always an explicit n-ary {@link #and}/{@link
 * #or}, so a mixed And/Or without explicit grouping is structurally impossible to build — the
 * flat-list-with-precedence ambiguity of typical query designers cannot be expressed at all (parentheses
 * are simply where you nest {@code and(...)}/{@code or(...)} calls).
 *
 * <p><b>Detached from any entity context.</b> A tree is built from plain field names and Java values — no
 * {@code Class<? extends KekropEntity>} is involved at construction time. Attaching it to a chain via
 * {@code KekropQuery.where(...)} is what validates it against one entity's known fields and attribute
 * types, eagerly, at that call — never deferred to {@code fetch}/{@code count}.
 *
 * <p><b>The {@code = NULL} trap is closed here, at the API level.</b> A {@code null} value in any
 * comparison operator ({@link Field#eq}, {@link Field#notEq}, {@link Field#lt}, {@link Field#lte}, {@link
 * Field#gt}, {@link Field#gte}, {@link Field#like}, {@link Field#likeIgnoreCase}, or a {@code null} element passed to
 * {@link Field#in})
 * fails fast with a {@link KekropDatabaseException} pointing to {@link Field#isNull}/{@link
 * Field#isNotNull} — SQL's silently-never-true {@code = NULL} semantics never reaches the database.
 *
 * <p><b>An enum value is accepted directly.</b> Every value-binding operator ({@link
 * Field#eq}, {@link Field#notEq}, {@link Field#lt}, {@link Field#lte}, {@link Field#gt}, {@link
 * Field#gte}, or an element of {@link Field#in}) accepts a Java {@code enum} constant directly —
 * {@code field("status").eq(UserStatus.ACTIVE)} needs no {@code .name} call from the caller. This
 * class stays a plain {@code Object}-typed API and performs no conversion itself; the value is resolved
 * to its stored {@link Enum#name()} form at bind time, in {@code kekrop-database-core}'s
 * {@code WhereResolver}, against the target attribute's own {@link ColumnType#ENUM} type.
 *
 * <p><b>Closed operator set.</b> {@code eq}, {@code notEq}, {@code lt}, {@code lte}, {@code gt},
 * {@code gte}, {@code like}, {@code likeIgnoreCase}, {@code in}, {@code isNull}, {@code isNotNull}; on a
 * {@code JSONB} attribute
 * also {@code contains}, {@code containedBy}, {@code hasKey}, {@code hasAnyKey}, {@code hasAllKeys} and
 * {@code path(...)} ({@code DATABASE-CONDITION-12}, {@code DATABASE-CONDITION-13}). Operators outside the
 * set: {@code DATABASE-CONDITION-5}. No operator applies to a {@code BYTES} attribute: a leaf over one is
 * refused when the condition is resolved, before any SQL ({@code DATABASE-CORE-WHERE-22}).
 *
 * <p><b>{@link #all}/{@link #none} — match-everything/match-nothing, standalone tree-level
 * conditions.</b> Neither is a leaf operator on a field: {@link #all} matches every row
 * (e.g. an administrator's unrestricted visibility filter) and {@link #none} matches no row (e.g. an
 * empty permitted-id visibility grant). Neither ever lifts the paging limit — each is only a filter,
 * composable with {@link #and}/{@link #or}/{@link #not} exactly like any other condition; {@code
 * kekrop-database-core}'s resolver may simplify an {@code and}/{@code or} tree containing one away
 * (documented there).
 *
 * <p><b>{@code in(...)} may legitimately be empty.</b> {@link Field#in(List)} accepts an
 * empty list — the caller-side shape a permitted-id filter naturally takes when nothing is permitted —
 * and matches no row, the same outcome as {@link #none}. The varargs {@link Field#in(Object, Object...)}
 * still requires at least one value at compile time, unchanged; use {@link Field#in(List)} when the
 * value list's own size (including zero) is not known until runtime.
 *
 * <p><b>{@code IN} rendering.</b> How a dialect renders {@link In} (see {@code WherePredicate.In}) never
 * changes {@code in(...)}'s own behavior ({@code DATABASE-CONDITION-10}).
 *
 * <p>Public sealed with nested record implementations — the {@code SchemaOperation} precedent ({@code
 * DATABASE-CONDITION-1}): core traverses this hierarchy exhaustively via a {@code switch}, and
 * {@code sealed} keeps the set closed — a new operator kind is a compile error in the resolver, not a
 * silent gap. Every nested record lives in this same file, so no explicit {@code permits} clause is
 * needed (the {@code BindSlot} precedent, {@code kekrop-database-core}).
 */
public sealed interface KekropCondition {

    /**
     * Starts a leaf condition on {@code fieldName}: the entity's Java field name, or the special key
     * {@code "id"} (the framework-owned surrogate id; expected value type {@link Long}). The returned
     * {@link Field} is a mid-expression builder only — user code never stores or names it; each of its
     * operator methods below returns a completed, immutable {@link KekropCondition} leaf.
     *
     * @param fieldName the field name this condition tests
     * @return a leaf-builder carrying the operator methods
     */
    static @NotNull Field field(@NotNull String fieldName) {
        return new Field(fieldName);
    }

    /**
     * Combines two or more conditions with logical AND. At least two operands are required — enforced
     * both by this signature (two explicit parameters plus varargs) at compile time and, since a nested
     * record's canonical constructor is implicitly {@code public} (JLS §9.5), by {@link And}'s own
     * compact constructor at runtime against direct construction of {@link And}.
     *
     * @param first the first operand
     * @param second the second operand
     * @param rest   any further operands beyond the required two
     * @return the composite AND condition
     */
    static @NotNull KekropCondition and(
            @NotNull KekropCondition first,
            @NotNull KekropCondition second,
            @NotNull KekropCondition @NotNull ... rest) {
        return new And(operandsOf(first, second, rest));
    }

    /**
     * Combines two or more conditions with logical OR. At least two operands are required, enforced by
     * this signature and, at runtime against direct construction, by {@link Or}'s own compact
     * constructor — mirroring {@link #and}.
     *
     * @param first the first operand
     * @param second the second operand
     * @param rest   any further operands beyond the required two
     * @return the composite OR condition
     */
    static @NotNull KekropCondition or(
            @NotNull KekropCondition first,
            @NotNull KekropCondition second,
            @NotNull KekropCondition @NotNull ... rest) {
        return new Or(operandsOf(first, second, rest));
    }

    /**
     * Negates {@code condition}. Taken deliberately as a first-class combinator: hand-expanding a
     * negation by De Morgan's laws is exactly the clumsiness this DSL exists to avoid.
     *
     * <p><b>SQL three-valued logic:</b> negating a predicate over a nullable attribute does not "flip" a
     * row where that attribute {@code IS NULL} into the result — SQL comparisons against {@code NULL}
     * evaluate to neither true nor false, so such a row is excluded both by the original predicate and by
     * its negation. If rows with a {@code NULL} attribute should be included, OR in an explicit {@link
     * Field#isNull()} alongside the negated condition.
     *
     * @param condition the condition to negate
     * @return the negated condition
     */
    static @NotNull KekropCondition not(@NotNull KekropCondition condition) {
        return new Not(Objects.requireNonNull(condition, "condition"));
    }

    /**
     * Matches every row — no restriction (e.g. an administrator's unrestricted visibility
     * filter). Never lifts the paging limit; it is only a filter, exactly like every other condition.
     *
     * @return the match-everything condition
     */
    static @NotNull KekropCondition all() {
        return new All();
    }

    /**
     * Matches no row (e.g. an empty permitted-id visibility grant) — the same outcome as
     * {@link Field#in(List)} called with an empty list.
     *
     * @return the match-nothing condition
     */
    static @NotNull KekropCondition none() {
        return new None();
    }

    private static @NotNull List<@NotNull KekropCondition> operandsOf(
            @NotNull KekropCondition first,
            @NotNull KekropCondition second,
            @NotNull KekropCondition @NotNull [] rest) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        Objects.requireNonNull(rest, "rest");
        List<KekropCondition> operands = new ArrayList<>();
        operands.add(first);
        operands.add(second);
        for (KekropCondition operand : rest) {
            operands.add(Objects.requireNonNull(operand, "rest element"));
        }
        return List.copyOf(operands);
    }

    /**
     * The shared "{@code = NULL} trap" guard every comparison-operator record below runs in its compact
     * constructor: {@code value == null} fails fast with an addressed {@link KekropDatabaseException}
     * naming the offending operator and pointing at {@link Field#isNull()}/{@link Field#isNotNull()},
     * rather than silently building a condition that would render SQL's never-true {@code = NULL}.
     */
    private static void rejectNullComparisonValue(
            @NotNull String fieldName, @Nullable Object value, @NotNull String operator) {
        if (value == null) {
            throw new KekropDatabaseException(
                    "field(\""
                            + fieldName
                            + "\")."
                            + operator
                            + "(null) is not allowed — SQL's '= NULL' "
                            + "never matches. Use field(\""
                            + fieldName
                            + "\").isNull() / "
                            + ".isNotNull() instead.");
        }
    }

    private static void rejectNullJson(
            @NotNull String fieldName, @Nullable String json, @NotNull String operator) {
        if (json == null) {
            throw new KekropDatabaseException(
                    "field(\""
                            + fieldName
                            + "\")."
                            + operator
                            + "(null) is not allowed — the JSON text "
                            + "must not be null (DATABASE-CONDITION-14).");
        }
    }

    /** The {@link PathField} method a user wrote for {@code operator}, so a message names real Java API. */
    private static @NotNull String pathMethodName(@NotNull PathOperator operator) {
        return switch (operator) {
            case EQ -> "eq";
            case NOT_EQ -> "notEq";
            case LT -> "lt";
            case LTE -> "lte";
            case GT -> "gt";
            case GTE -> "gte";
            case LIKE -> "like";
        };
    }

    /** Rejects a {@code null} or empty key / path element of a JSONB leaf, naming the leaf and the rule. */
    private static void requireNonEmptyText(
            @NotNull String fieldName,
            @Nullable String text,
            @NotNull String operator,
            @NotNull String what) {
        if (text == null || text.isEmpty()) {
            throw new KekropDatabaseException(
                    "field(\""
                            + fieldName
                            + "\")."
                            + operator
                            + "(...) requires a non-null, non-empty "
                            + what
                            + ", got "
                            + (text == null ? "null" : "an empty string")
                            + " (DATABASE-CONDITION-14).");
        }
    }

    /** The shared guard of a JSONB key list or path: a non-empty list of non-empty elements. */
    private static @NotNull List<@NotNull String> requireNonEmptyTexts(
            @NotNull String fieldName,
            @Nullable List<@Nullable String> texts,
            @NotNull String operator,
            @NotNull String what) {
        if (texts == null || texts.isEmpty()) {
            throw new KekropDatabaseException(
                    "field(\""
                            + fieldName
                            + "\")."
                            + operator
                            + "(...) requires at least one "
                            + what
                            + " (DATABASE-CONDITION-14).");
        }
        for (String text : texts) {
            requireNonEmptyText(fieldName, text, operator, what);
        }
        return List.copyOf(texts);
    }

    /**
     * The shared guard of a {@code path(...).in} value list: no element may be {@code null}; returns an
     * unmodifiable copy typed not-null, so a caller can hand it where a not-null element type is expected.
     */
    private static @NotNull List<@NotNull String> requireNonNullValues(
            @NotNull String fieldName, @NotNull List<@Nullable String> values) {
        for (String value : values) {
            rejectNullComparisonValue(fieldName, value, "path(...).in");
        }
        return List.copyOf(values);
    }

    private static @NotNull List<@Nullable String> textsOf(
            @Nullable String first, @Nullable String @NotNull [] rest) {
        Objects.requireNonNull(rest, "rest");
        List<String> texts = new ArrayList<>(rest.length + 1);
        texts.add(first);
        Collections.addAll(texts, rest);
        return texts;
    }

    // --- combinators
    // --------------------------------------------------------------------------------

    /**
     * Logical AND of two or more operands (n-ary; {@link #and} is the intended way to build one). At
     * least two operands are required: an empty or singleton {@code And} would resolve to invalid or
     * meaningless SQL, so the compact constructor rejects it — even when this record is constructed
     * directly, bypassing {@link #and} (a nested record's canonical constructor is implicitly
     * {@code public}, JLS §9.5).
     */
    record And(@NotNull List<@NotNull KekropCondition> operands) implements KekropCondition {
        public And {
            Objects.requireNonNull(operands, "operands");
            operands = List.copyOf(operands);
            if (operands.size() < 2) {
                throw new KekropDatabaseException(
                        "KekropCondition.And requires at least two operands, got "
                                + operands.size()
                                + " — build a composite condition via KekropCondition.and(first, second, "
                                + "rest...).");
            }
        }
    }

    /**
     * Logical OR of two or more operands (n-ary; {@link #or} is the intended way to build one). At
     * least two operands are required, enforced by the compact constructor even against direct
     * construction — the same guarantee as {@link And}.
     */
    record Or(@NotNull List<@NotNull KekropCondition> operands) implements KekropCondition {
        public Or {
            Objects.requireNonNull(operands, "operands");
            operands = List.copyOf(operands);
            if (operands.size() < 2) {
                throw new KekropDatabaseException(
                        "KekropCondition.Or requires at least two operands, got "
                                + operands.size()
                                + " — build a composite condition via KekropCondition.or(first, second, "
                                + "rest...).");
            }
        }
    }

    /** Logical negation of one operand ({@link #not} is the only way to build one). */
    record Not(@NotNull KekropCondition operand) implements KekropCondition {
        public Not {
            Objects.requireNonNull(operand, "operand");
        }
    }

    /**
     * Matches every row ({@link #all} is the only way to build one). Carries no state — every
     * instance is interchangeable.
     */
    record All() implements KekropCondition {}

    /**
     * Matches no row ({@link #none} is the only way to build one). Carries no state — every
     * instance is interchangeable.
     */
    record None() implements KekropCondition {}

    // --- leaf operators
    // -------------------------------------------------------------------------------

    /**
     * {@code fieldName = value} ({@link Field#eq}). {@link #value()} is never {@code null} once
     * constructed — the compact constructor rejects it (see the class Javadoc's "{@code = NULL} trap").
     */
    record Eq(@NotNull String fieldName, @Nullable Object value) implements KekropCondition {
        public Eq {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullComparisonValue(fieldName, value, "eq");
        }
    }

    /**
     * {@code fieldName <> value} ({@link Field#notEq}); the same {@code = NULL} trap as {@link Eq}.
     *
     * <p><b>SQL three-valued logic:</b> a row where {@code fieldName IS NULL} is excluded by this
     * comparison — {@code NULL <> value} is never true in SQL. OR in an explicit {@link
     * Field#isNull()} alongside this condition if rows with a {@code NULL} attribute should be
     * included.
     */
    record NotEq(@NotNull String fieldName, @Nullable Object value) implements KekropCondition {
        public NotEq {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullComparisonValue(fieldName, value, "notEq");
        }
    }

    /** {@code fieldName < value} ({@link Field#lt}); no meaningful order on a {@code BOOL} attribute. */
    record Lt(@NotNull String fieldName, @Nullable Object value) implements KekropCondition {
        public Lt {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullComparisonValue(fieldName, value, "lt");
        }
    }

    /** {@code fieldName <= value} ({@link Field#lte}); no meaningful order on a {@code BOOL} attribute. */
    record Lte(@NotNull String fieldName, @Nullable Object value) implements KekropCondition {
        public Lte {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullComparisonValue(fieldName, value, "lte");
        }
    }

    /** {@code fieldName > value} ({@link Field#gt}); no meaningful order on a {@code BOOL} attribute. */
    record Gt(@NotNull String fieldName, @Nullable Object value) implements KekropCondition {
        public Gt {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullComparisonValue(fieldName, value, "gt");
        }
    }

    /** {@code fieldName >= value} ({@link Field#gte}); no meaningful order on a {@code BOOL} attribute. */
    record Gte(@NotNull String fieldName, @Nullable Object value) implements KekropCondition {
        public Gte {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullComparisonValue(fieldName, value, "gte");
        }
    }

    /**
     * {@code fieldName LIKE pattern} ({@link Field#like}); applicable only to {@code STRING}/{@code TEXT}
     * attributes (checked at {@code where(...)} attach time, not here — this tree is built detached from
     * any entity context). Wildcard escaping is the caller's own concern; {@link LikePattern} builds a
     * literal-matching pattern from raw text. {@link #pattern()} is never
     * {@code null} once constructed — the compact constructor rejects it, the same {@code = NULL} trap
     * as every other comparison operator (see the class Javadoc).
     */
    record Like(@NotNull String fieldName, @Nullable String pattern) implements KekropCondition {
        public Like {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullComparisonValue(fieldName, pattern, "like");
        }
    }

    /**
     * {@code fieldName ILIKE pattern} ({@link Field#likeIgnoreCase}): the {@link Like} pattern syntax with
     * letter case ignored; applicable only to {@code STRING}/{@code TEXT} attributes (checked at
     * {@code where(...)} attach time). {@link #pattern()} is never {@code null} once constructed — the
     * compact constructor rejects it.
     */
    record LikeIgnoreCase(@NotNull String fieldName, @Nullable String pattern)
            implements KekropCondition {
        public LikeIgnoreCase {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullComparisonValue(fieldName, pattern, "likeIgnoreCase");
        }
    }

    /**
     * {@code fieldName IN (values...)} ({@link Field#in}). {@link #values} may legitimately be empty
     * ({@link Field#in(List)} accepts an empty list) — an empty {@code IN} matches no row,
     * the same outcome as {@link #none}; only {@link Field#in(Object, Object...)}'s own signature still
     * requires at least one value. Every element is subject to the same {@code = NULL} trap as
     * {@link Eq}.
     */
    record In(@NotNull String fieldName, @NotNull List<@NotNull Object> values)
            implements KekropCondition {
        public In {
            Objects.requireNonNull(fieldName, "fieldName");
            Objects.requireNonNull(values, "values");
            for (Object value : values) {
                rejectNullComparisonValue(fieldName, value, "in");
            }
            values = List.copyOf(values);
        }
    }

    /** {@code fieldName IS NULL} ({@link Field#isNull}). */
    record IsNull(@NotNull String fieldName) implements KekropCondition {
        public IsNull {
            Objects.requireNonNull(fieldName, "fieldName");
        }
    }

    /** {@code fieldName IS NOT NULL} ({@link Field#isNotNull}). */
    record IsNotNull(@NotNull String fieldName) implements KekropCondition {
        public IsNotNull {
            Objects.requireNonNull(fieldName, "fieldName");
        }
    }

    // --- JSONB leaf operators
    // -------------------------------------------------------------------------

    /**
     * The operators a {@link PathCompare} may carry: the string comparison set over a path's text
     * ({@code DATABASE-CONDITION-13}). Additive-only: a new constant is a new operator, and every layer that
     * switches over it must handle it ({@code DATABASE-CONDITION-11}).
     */
    enum PathOperator {
        /** {@code = ?}. */
        EQ,
        /** {@code <> ?}. */
        NOT_EQ,
        /** {@code < ?}. */
        LT,
        /** {@code <= ?}. */
        LTE,
        /** {@code > ?}. */
        GT,
        /** {@code >= ?}. */
        GTE,
        /** {@code LIKE ?}. */
        LIKE
    }

    /**
     * {@code fieldName @> json::jsonb} ({@link Field#contains}); valid only on a {@code JSONB} attribute.
     * {@code json} is the application's text and is not parsed here; an empty string is not refused.
     */
    record Contains(@NotNull String fieldName, @Nullable String json) implements KekropCondition {
        public Contains {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullJson(fieldName, json, "contains");
        }
    }

    /** {@code fieldName <@ json::jsonb} ({@link Field#containedBy}); valid only on a {@code JSONB} attribute. */
    record ContainedBy(@NotNull String fieldName, @Nullable String json)
            implements KekropCondition {
        public ContainedBy {
            Objects.requireNonNull(fieldName, "fieldName");
            rejectNullJson(fieldName, json, "containedBy");
        }
    }

    /** {@code fieldName ? key} ({@link Field#hasKey}); valid only on a {@code JSONB} attribute. */
    record HasKey(@NotNull String fieldName, @Nullable String key) implements KekropCondition {
        public HasKey {
            Objects.requireNonNull(fieldName, "fieldName");
            requireNonEmptyText(fieldName, key, "hasKey", "key");
        }
    }

    /** {@code fieldName ?| keys} ({@link Field#hasAnyKey}); {@code keys} is an unmodifiable non-empty copy. */
    record HasAnyKey(@NotNull String fieldName, @NotNull List<@NotNull String> keys)
            implements KekropCondition {
        public HasAnyKey {
            Objects.requireNonNull(fieldName, "fieldName");
            keys = requireNonEmptyTexts(fieldName, keys, "hasAnyKey", "key");
        }
    }

    /** {@code fieldName ?& keys} ({@link Field#hasAllKeys}); {@code keys} is an unmodifiable non-empty copy. */
    record HasAllKeys(@NotNull String fieldName, @NotNull List<@NotNull String> keys)
            implements KekropCondition {
        public HasAllKeys {
            Objects.requireNonNull(fieldName, "fieldName");
            keys = requireNonEmptyTexts(fieldName, keys, "hasAllKeys", "key");
        }
    }

    /**
     * {@code (fieldName #>> path) <operator> value} ({@link PathField}): compares the text at the path.
     * {@code value} is never {@code null} once constructed (the {@code = NULL} trap).
     */
    record PathCompare(
            @NotNull String fieldName,
            @NotNull List<@NotNull String> path,
            @NotNull PathOperator operator,
            @Nullable String value)
            implements KekropCondition {
        public PathCompare {
            Objects.requireNonNull(fieldName, "fieldName");
            path = requireNonEmptyTexts(fieldName, path, "path", "path element");
            Objects.requireNonNull(operator, "operator");
            rejectNullComparisonValue(fieldName, value, "path(...)." + pathMethodName(operator));
        }
    }

    /** {@code (fieldName #>> path) IN (values)} ({@link PathField#in}); {@code values} may be empty. */
    record PathIn(
            @NotNull String fieldName,
            @NotNull List<@NotNull String> path,
            @NotNull List<@NotNull String> values)
            implements KekropCondition {
        public PathIn {
            Objects.requireNonNull(fieldName, "fieldName");
            path = requireNonEmptyTexts(fieldName, path, "path", "path element");
            Objects.requireNonNull(values, "values");
            values = requireNonNullValues(fieldName, values);
        }
    }

    /** {@code (fieldName #>> path) IS NULL} ({@link PathField#isNull}); matches a missing path. */
    record PathIsNull(@NotNull String fieldName, @NotNull List<@NotNull String> path)
            implements KekropCondition {
        public PathIsNull {
            Objects.requireNonNull(fieldName, "fieldName");
            path = requireNonEmptyTexts(fieldName, path, "path", "path element");
        }
    }

    /** {@code (fieldName #>> path) IS NOT NULL} ({@link PathField#isNotNull}). */
    record PathIsNotNull(@NotNull String fieldName, @NotNull List<@NotNull String> path)
            implements KekropCondition {
        public PathIsNotNull {
            Objects.requireNonNull(fieldName, "fieldName");
            path = requireNonEmptyTexts(fieldName, path, "path", "path element");
        }
    }

    // --- leaf builder
    // ---------------------------------------------------------------------------------

    /**
     * The mid-expression leaf-builder returned by {@link KekropCondition#field}. Never named or stored by
     * user code — each operator method below returns a completed, immutable {@link KekropCondition}.
     */
    final class Field {
        private final @NotNull String fieldName;

        private Field(@NotNull String fieldName) {
            this.fieldName = Objects.requireNonNull(fieldName, "fieldName");
        }

        /**
         * {@code fieldName = value}. {@code value} MUST NOT be {@code null} — use {@link #isNull()}.
         *
         * @param value the value to compare equal
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition eq(@Nullable Object value) {
            return new Eq(fieldName, value);
        }

        /**
         * {@code fieldName <> value}. {@code value} MUST NOT be {@code null} — use {@link #isNotNull()}.
         * See {@link NotEq} for the SQL three-valued-logic caveat: a {@code NULL} row is excluded, not
         * matched.
         *
         * @param value the value to compare unequal
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition notEq(@Nullable Object value) {
            return new NotEq(fieldName, value);
        }

        /**
         * {@code fieldName < value}; no meaningful order on a {@code BOOL} attribute.
         *
         * @param value the exclusive upper bound
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition lt(@Nullable Object value) {
            return new Lt(fieldName, value);
        }

        /**
         * {@code fieldName <= value}; no meaningful order on a {@code BOOL} attribute.
         *
         * @param value the inclusive upper bound
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition lte(@Nullable Object value) {
            return new Lte(fieldName, value);
        }

        /**
         * {@code fieldName > value}; no meaningful order on a {@code BOOL} attribute.
         *
         * @param value the exclusive lower bound
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition gt(@Nullable Object value) {
            return new Gt(fieldName, value);
        }

        /**
         * {@code fieldName >= value}; no meaningful order on a {@code BOOL} attribute.
         *
         * @param value the inclusive lower bound
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition gte(@Nullable Object value) {
            return new Gte(fieldName, value);
        }

        /**
         * {@code fieldName LIKE pattern}; only applicable to {@code STRING}/{@code TEXT} attributes.
         * {@code pattern} MUST NOT be {@code null} — use {@link #isNull()}/{@link #isNotNull()}. Build a
         * pattern from raw user text with {@link LikePattern#contains}; the case-insensitive counterpart is
         * {@link #likeIgnoreCase}.
         *
         * @param pattern the SQL {@code LIKE} pattern, wildcard escaping left to the caller
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code pattern} is {@code null}
         */
        public @NotNull KekropCondition like(@Nullable String pattern) {
            return new Like(fieldName, pattern);
        }

        /**
         * {@code fieldName} matches the SQL {@code LIKE} pattern ignoring letter case (PostgreSQL
         * {@code ILIKE}); the pattern syntax is that of {@link #like}. Only applicable to
         * {@code STRING}/{@code TEXT} attributes (checked at {@code where(...)} attach time, not here).
         * {@code pattern} MUST NOT be {@code null} — use {@link #isNull()}/{@link #isNotNull()}. Build a
         * pattern from raw user text with {@link LikePattern#contains}.
         *
         * @param pattern the SQL {@code LIKE} pattern, wildcard escaping left to the caller
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code pattern} is {@code null}
         */
        public @NotNull KekropCondition likeIgnoreCase(@Nullable String pattern) {
            return new LikeIgnoreCase(fieldName, pattern);
        }

        /**
         * {@code fieldName IN (first, rest...)}. At least one value is required, enforced by this
         * signature (an explicit first parameter plus varargs) — an empty {@code in()} is unrepresentable.
         *
         * @param first the required first value
         * @param rest  any further values beyond the required one
         * @return the leaf condition
         * @throws KekropDatabaseException if any value is {@code null}
         */
        public @NotNull KekropCondition in(
                @Nullable Object first, @Nullable Object @NotNull ... rest) {
            Objects.requireNonNull(rest, "rest");
            List<Object> values = new ArrayList<>();
            values.add(first);
            Collections.addAll(values, rest);
            return new In(fieldName, values);
        }

        /**
         * {@code fieldName IN (values)}. Unlike {@link #in(Object, Object...)}, {@code values} may
         * legitimately be empty — the caller-side shape a permitted-id filter naturally
         * takes when nothing is permitted, matching no row (the same outcome as {@link
         * KekropCondition#none}), with no special-cased branch needed at the call site. Use this
         * overload whenever the value list's own size, including possibly zero, is not known until
         * runtime; use {@link #in(Object, Object...)} for a fixed, non-empty, compile-time-known list.
         *
         * @param values the values to match against, possibly empty; each element subject to the same
         *               {@code = NULL} trap as {@link #eq}
         * @return the leaf condition
         * @throws KekropDatabaseException if an element is {@code null}
         */
        @SuppressWarnings(
                "NullableProblems") // the element type is @Nullable here deliberately, so a
        // caller passing a null element gets In's own compact-constructor fail-fast rejection
        // (rejectNullComparisonValue) rather than an NPE — it never actually reaches In.values() as
        // a
        // stored @NotNull element.
        public @NotNull KekropCondition in(@NotNull List<@Nullable Object> values) {
            Objects.requireNonNull(values, "values");
            return new In(fieldName, new ArrayList<>(values));
        }

        /**
         * {@code fieldName IS NULL}.
         *
         * @return the leaf condition
         */
        public @NotNull KekropCondition isNull() {
            return new IsNull(fieldName);
        }

        /**
         * {@code fieldName IS NOT NULL}.
         *
         * @return the leaf condition
         */
        public @NotNull KekropCondition isNotNull() {
            return new IsNotNull(fieldName);
        }

        /**
         * {@code fieldName @> json::jsonb}: the document contains {@code json}. {@code JSONB} attributes only
         * ({@code DATABASE-CORE-WHERE-17}).
         *
         * @param json the JSON text; never {@code null}. Not parsed here: text the database rejects fails at
         *             execution ({@code DATABASE-CORE-WHERE-20}); an empty string is not refused here
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code json} is {@code null}
         */
        public @NotNull KekropCondition contains(@Nullable String json) {
            return new Contains(fieldName, json);
        }

        /**
         * {@code fieldName <@ json::jsonb}: the document is contained in {@code json}. {@code JSONB}
         * attributes only ({@code DATABASE-CORE-WHERE-17}).
         *
         * @param json the JSON text; never {@code null}. Not parsed here: text the database rejects fails at
         *             execution ({@code DATABASE-CORE-WHERE-20}); an empty string is not refused here
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code json} is {@code null}
         */
        public @NotNull KekropCondition containedBy(@Nullable String json) {
            return new ContainedBy(fieldName, json);
        }

        /**
         * The document has {@code key} as a top-level key or top-level array string element
         * ({@code DATABASE-CORE-WHERE-19}). {@code JSONB} attributes only.
         *
         * @param key the key; never {@code null} or empty
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code key} is {@code null} or empty
         */
        public @NotNull KekropCondition hasKey(@Nullable String key) {
            return new HasKey(fieldName, key);
        }

        /**
         * The document has at least one of the keys, matched as in {@link #hasKey}. {@code JSONB}
         * attributes only.
         *
         * @param first the required first key; never {@code null} or empty
         * @param rest  any further keys; none may be {@code null} or empty
         * @return the leaf condition, holding the keys in call order
         * @throws KekropDatabaseException if a key is {@code null} or empty
         */
        public @NotNull KekropCondition hasAnyKey(
                @Nullable String first, @Nullable String @NotNull ... rest) {
            return new HasAnyKey(
                    fieldName,
                    requireNonEmptyTexts(fieldName, textsOf(first, rest), "hasAnyKey", "key"));
        }

        /**
         * The document has every one of the keys, matched as in {@link #hasKey}. {@code JSONB}
         * attributes only.
         *
         * @param first the required first key; never {@code null} or empty
         * @param rest  any further keys; none may be {@code null} or empty
         * @return the leaf condition, holding the keys in call order
         * @throws KekropDatabaseException if a key is {@code null} or empty
         */
        public @NotNull KekropCondition hasAllKeys(
                @Nullable String first, @Nullable String @NotNull ... rest) {
            return new HasAllKeys(
                    fieldName,
                    requireNonEmptyTexts(fieldName, textsOf(first, rest), "hasAllKeys", "key"));
        }

        /**
         * Starts a text comparison on the value at a path inside the document ({@code #>>}); an element may
         * be an array index such as {@code "0"}. {@code JSONB} attributes only
         * ({@code DATABASE-CONDITION-13}).
         *
         * @param first the required first path element; never {@code null} or empty
         * @param rest  any further path elements; none may be {@code null} or empty
         * @return the path builder
         * @throws KekropDatabaseException if a path element is {@code null} or empty
         */
        public @NotNull PathField path(@Nullable String first, @Nullable String @NotNull ... rest) {
            return new PathField(
                    fieldName,
                    requireNonEmptyTexts(fieldName, textsOf(first, rest), "path", "path element"));
        }
    }

    /**
     * The mid-expression builder returned by {@link Field#path}: the string operator set over the text at a
     * JSONB path ({@code DATABASE-CONDITION-13}). Every comparison is on text, so a number or boolean at
     * the path is compared by its literal text. A missing path is SQL {@code NULL}, so {@link #isNull()}
     * matches it and every comparison excludes it. Never stored by user code, like {@link Field}.
     */
    final class PathField {
        private final @NotNull String fieldName;
        private final @NotNull List<@NotNull String> path;

        private PathField(@NotNull String fieldName, @NotNull List<@NotNull String> path) {
            this.fieldName = fieldName;
            this.path = path;
        }

        /**
         * Text at the path equals {@code value}.
         *
         * @param value the text to compare, never {@code null}
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition eq(@Nullable String value) {
            return new PathCompare(fieldName, path, PathOperator.EQ, value);
        }

        /**
         * Text at the path differs from {@code value}; a missing path is excluded.
         *
         * @param value the text to compare, never {@code null}
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition notEq(@Nullable String value) {
            return new PathCompare(fieldName, path, PathOperator.NOT_EQ, value);
        }

        /**
         * Text at the path is less than {@code value}.
         *
         * @param value the exclusive upper bound, never {@code null}
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition lt(@Nullable String value) {
            return new PathCompare(fieldName, path, PathOperator.LT, value);
        }

        /**
         * Text at the path is less than or equal to {@code value}.
         *
         * @param value the inclusive upper bound, never {@code null}
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition lte(@Nullable String value) {
            return new PathCompare(fieldName, path, PathOperator.LTE, value);
        }

        /**
         * Text at the path is greater than {@code value}.
         *
         * @param value the exclusive lower bound, never {@code null}
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition gt(@Nullable String value) {
            return new PathCompare(fieldName, path, PathOperator.GT, value);
        }

        /**
         * Text at the path is greater than or equal to {@code value}.
         *
         * @param value the inclusive lower bound, never {@code null}
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code value} is {@code null}
         */
        public @NotNull KekropCondition gte(@Nullable String value) {
            return new PathCompare(fieldName, path, PathOperator.GTE, value);
        }

        /**
         * Text at the path matches the SQL {@code LIKE} pattern.
         *
         * @param pattern the pattern, never {@code null}; wildcard escaping is the caller's concern
         * @return the leaf condition
         * @throws KekropDatabaseException if {@code pattern} is {@code null}
         */
        public @NotNull KekropCondition like(@Nullable String pattern) {
            return new PathCompare(fieldName, path, PathOperator.LIKE, pattern);
        }

        /**
         * Text at the path is one of the values.
         *
         * @param first the required first value; never {@code null}
         * @param rest  any further values; none may be {@code null}
         * @return the leaf condition
         * @throws KekropDatabaseException if a value is {@code null}
         */
        public @NotNull KekropCondition in(
                @Nullable String first, @Nullable String @NotNull ... rest) {
            return new PathIn(
                    fieldName, path, requireNonNullValues(fieldName, textsOf(first, rest)));
        }

        /**
         * Text at the path is one of the values; an empty list matches no row.
         *
         * @param values the values, possibly empty; no element may be {@code null}
         * @return the leaf condition
         * @throws KekropDatabaseException if an element is {@code null}
         */
        public @NotNull KekropCondition in(@NotNull List<@Nullable String> values) {
            Objects.requireNonNull(values, "values");
            return new PathIn(fieldName, path, requireNonNullValues(fieldName, values));
        }

        /**
         * The path is missing, or holds a JSON null, or the document is SQL {@code NULL}.
         *
         * @return the leaf condition
         */
        public @NotNull KekropCondition isNull() {
            return new PathIsNull(fieldName, path);
        }

        /**
         * The path is present with a non-null value.
         *
         * @return the leaf condition
         */
        public @NotNull KekropCondition isNotNull() {
            return new PathIsNotNull(fieldName, path);
        }
    }
}

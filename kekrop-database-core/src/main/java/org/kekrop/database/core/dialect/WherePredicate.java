package org.kekrop.database.core.dialect;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;

/**
 * The resolved where-filter predicate tree ({@code DATABASE-CORE-DIALECT-20}) — the
 * dialect-facing counterpart of the api-side {@code org.kekrop.database.KekropCondition}: physical
 * column names, operator kinds, and bind-value INDEXES, never the values themselves. Core (the
 * {@code crud}-package-private {@code WhereResolver}) flattens a {@code KekropCondition} tree's values
 * into one ordered bind-value list at {@code where(...)} resolution time; a {@link Dialect} renders the
 * WHERE text from this tree via an exhaustive {@code switch} (as for {@code SchemaOperation}), so core
 * never sees SQL in either direction.
 *
 * <p>Immutable value carrier: records, the same idiom as {@link SortKey}/{@link BindSlot}. Every
 * nested record lives in this same file, so no explicit {@code permits} clause is needed. A {@code null}
 * component or list element raises {@link NullPointerException} at construction. The JSONB nodes
 * ({@link Contains} to {@link PathIsNotNull}) are produced only against a {@code JSONB} column
 * ({@code DATABASE-CORE-WHERE-17}); how a dialect renders them is its own contract.
 */
public sealed interface WherePredicate {

    /**
     * Logical AND of two or more already-resolved operands. At least two operands are required,
     * mirroring {@code KekropCondition.And}: a nested record's canonical constructor is implicitly
     * {@code public} (JLS §9.5), so this guard is the last line of defense against direct construction of
     * an empty or singleton {@code And} that would render as invalid SQL.
     *
     * @param operands the operands, at least two, held as an unmodifiable defensive copy
     */
    record And(@NotNull List<@NotNull WherePredicate> operands) implements WherePredicate {
        /**
         * Validates the component and takes the defensive copy.
         *
         * @throws NullPointerException    if {@code operands} or an element is {@code null}
         * @throws KekropDatabaseException if fewer than two operands are given
         */
        public And {
            Objects.requireNonNull(operands, "operands");
            operands = List.copyOf(operands);
            if (operands.size() < 2) {
                throw new KekropDatabaseException(
                        "WherePredicate.And requires at least two operands, got "
                                + operands.size()
                                + ".");
            }
        }
    }

    /**
     * Logical OR of two or more already-resolved operands. At least two operands are required, enforced
     * the same way as {@link And}.
     *
     * @param operands the operands, at least two, held as an unmodifiable defensive copy
     */
    record Or(@NotNull List<@NotNull WherePredicate> operands) implements WherePredicate {
        /**
         * Validates the component and takes the defensive copy.
         *
         * @throws NullPointerException    if {@code operands} or an element is {@code null}
         * @throws KekropDatabaseException if fewer than two operands are given
         */
        public Or {
            Objects.requireNonNull(operands, "operands");
            operands = List.copyOf(operands);
            if (operands.size() < 2) {
                throw new KekropDatabaseException(
                        "WherePredicate.Or requires at least two operands, got "
                                + operands.size()
                                + ".");
            }
        }
    }

    /**
     * Logical negation of one already-resolved operand.
     *
     * @param operand the negated predicate
     */
    record Not(@NotNull WherePredicate operand) implements WherePredicate {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code operand} is {@code null}
         */
        public Not {
            Objects.requireNonNull(operand, "operand");
        }
    }

    /**
     * Matches every row — {@code TRUE} (the resolved counterpart of the api-side {@code
     * KekropCondition.all}). Carries no state — every instance is interchangeable.
     */
    record All() implements WherePredicate {}

    /**
     * Matches no row — {@code FALSE} (the resolved counterpart of the api-side {@code
     * KekropCondition.none}). Carries no state — every instance is interchangeable.
     */
    record None() implements WherePredicate {}

    /**
     * A single-value comparison: {@code column <operator> ?}, the {@code ?} bound from the flattened
     * where-clause value list at {@link #valueIndex()}.
     *
     * @param column     the physical column name
     * @param operator   the comparison operator
     * @param valueIndex the index into the flattened where-clause value list
     */
    record Comparison(@NotNull String column, @NotNull Operator operator, int valueIndex)
            implements WherePredicate {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code column} or {@code operator} is {@code null}
         */
        public Comparison {
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(operator, "operator");
        }
    }

    /**
     * {@code column IN (values...)}, resolved but not yet rendered: a {@link Dialect} decides, per
     * {@link #type}, whether to render this as an expanded {@code IN (?, ?, ...)} (one {@code ?} per
     * entry of {@link #valueIndexes}) or as a single {@code column = ANY(?)} array parameter — see
     * {@code PostgresDialect.renderWhere} for which {@link ColumnType}s get which shape. {@link
     * #valueIndexes} may be empty (the api-side {@code KekropCondition.In} accepts no values): an empty
     * {@code IN} matches no row, and the dialect renders it as {@code FALSE}, never as invalid SQL and
     * without a bind slot.
     *
     * @param column       the physical column name
     * @param type         the column's logical type — the rendering dialect consults this to choose the
     *                     rendering shape and, for the array shape, the array's element type
     * @param valueIndexes the ordered indexes into the flattened where-clause value list, possibly empty
     */
    record In(
            @NotNull String column,
            @NotNull ColumnType type,
            @NotNull List<@NotNull Integer> valueIndexes)
            implements WherePredicate {
        /**
         * Validates the components and takes the defensive copy of {@code valueIndexes}.
         *
         * @throws NullPointerException if a component, or an element of {@code valueIndexes}, is
         *                              {@code null}
         */
        public In {
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(valueIndexes, "valueIndexes");
            valueIndexes = List.copyOf(valueIndexes);
        }
    }

    /**
     * {@code column IS NULL}.
     *
     * @param column the physical column name
     */
    record IsNull(@NotNull String column) implements WherePredicate {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code column} is {@code null}
         */
        public IsNull {
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * {@code column IS NOT NULL}.
     *
     * @param column the physical column name
     */
    record IsNotNull(@NotNull String column) implements WherePredicate {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code column} is {@code null}
         */
        public IsNotNull {
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * {@code column @> ?::jsonb} — containment; the value at {@code valueIndex} is typed {@code JSONB}.
     *
     * @param column     the physical column name
     * @param valueIndex the index of the JSON text in the flattened where-clause value list
     */
    record Contains(@NotNull String column, int valueIndex) implements WherePredicate {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code column} is {@code null}
         */
        public Contains {
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * {@code column <@ ?::jsonb} — the inverse containment; the value is typed {@code JSONB}.
     *
     * @param column     the physical column name
     * @param valueIndex the index of the JSON text in the flattened where-clause value list
     */
    record ContainedBy(@NotNull String column, int valueIndex) implements WherePredicate {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code column} is {@code null}
         */
        public ContainedBy {
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Top-level key existence of one key (PostgreSQL renders {@code ?}); the key is typed {@code TEXT}.
     *
     * @param column     the physical column name
     * @param valueIndex the index of the key in the flattened where-clause value list
     */
    record HasKey(@NotNull String column, int valueIndex) implements WherePredicate {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code column} is {@code null}
         */
        public HasKey {
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Existence of any of the keys (PostgreSQL renders {@code ?|}); every key is typed {@code TEXT}.
     *
     * @param column     the physical column name
     * @param keyIndexes the indexes of the keys in the flattened where-clause value list
     */
    record HasAnyKey(@NotNull String column, @NotNull List<@NotNull Integer> keyIndexes)
            implements WherePredicate {
        /**
         * Validates the components and takes the defensive copy.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        public HasAnyKey {
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(keyIndexes, "keyIndexes");
            keyIndexes = List.copyOf(keyIndexes);
        }
    }

    /**
     * Existence of all of the keys (PostgreSQL renders {@code ?&}); every key is typed {@code TEXT}.
     *
     * @param column     the physical column name
     * @param keyIndexes the indexes of the keys in the flattened where-clause value list
     */
    record HasAllKeys(@NotNull String column, @NotNull List<@NotNull Integer> keyIndexes)
            implements WherePredicate {
        /**
         * Validates the components and takes the defensive copy.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        public HasAllKeys {
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(keyIndexes, "keyIndexes");
            keyIndexes = List.copyOf(keyIndexes);
        }
    }

    /**
     * A comparison of the text at a JSONB path: {@code (column #>> path) <operator> ?}. Path elements and
     * the value are typed {@code TEXT}.
     *
     * @param column      the physical column name
     * @param pathIndexes the indexes of the path elements in the flattened where-clause value list
     * @param operator    the comparison operator
     * @param valueIndex  the index of the compared value
     */
    record PathComparison(
            @NotNull String column,
            @NotNull List<@NotNull Integer> pathIndexes,
            @NotNull Operator operator,
            int valueIndex)
            implements WherePredicate {
        /**
         * Validates the components and takes the defensive copy.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        public PathComparison {
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(pathIndexes, "pathIndexes");
            Objects.requireNonNull(operator, "operator");
            pathIndexes = List.copyOf(pathIndexes);
        }
    }

    /**
     * {@code (column #>> path) IN (values)}; {@code valueIndexes} may be empty (matches no row).
     *
     * @param column       the physical column name
     * @param pathIndexes  the indexes of the path elements
     * @param valueIndexes the indexes of the compared values, possibly empty
     */
    record PathIn(
            @NotNull String column,
            @NotNull List<@NotNull Integer> pathIndexes,
            @NotNull List<@NotNull Integer> valueIndexes)
            implements WherePredicate {
        /**
         * Validates the components and takes the defensive copies.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        public PathIn {
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(pathIndexes, "pathIndexes");
            Objects.requireNonNull(valueIndexes, "valueIndexes");
            pathIndexes = List.copyOf(pathIndexes);
            valueIndexes = List.copyOf(valueIndexes);
        }
    }

    /**
     * {@code (column #>> path) IS NULL}.
     *
     * @param column      the physical column name
     * @param pathIndexes the indexes of the path elements
     */
    record PathIsNull(@NotNull String column, @NotNull List<@NotNull Integer> pathIndexes)
            implements WherePredicate {
        /**
         * Validates the components and takes the defensive copy.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        public PathIsNull {
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(pathIndexes, "pathIndexes");
            pathIndexes = List.copyOf(pathIndexes);
        }
    }

    /**
     * {@code (column #>> path) IS NOT NULL}.
     *
     * @param column      the physical column name
     * @param pathIndexes the indexes of the path elements
     */
    record PathIsNotNull(@NotNull String column, @NotNull List<@NotNull Integer> pathIndexes)
            implements WherePredicate {
        /**
         * Validates the components and takes the defensive copy.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        public PathIsNotNull {
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(pathIndexes, "pathIndexes");
            pathIndexes = List.copyOf(pathIndexes);
        }
    }

    /**
     * The closed comparison-operator set a {@link Comparison} or {@link PathComparison} node may carry.
     * A new constant must be handled by every dialect that renders a comparison.
     */
    enum Operator {
        /** {@code column = ?}. */
        EQ,
        /** {@code column <> ?}. */
        NOT_EQ,
        /** {@code column < ?}; no meaningful order on a {@code BOOL} column. */
        LT,
        /** {@code column <= ?}; no meaningful order on a {@code BOOL} column. */
        LTE,
        /** {@code column > ?}; no meaningful order on a {@code BOOL} column. */
        GT,
        /** {@code column >= ?}; no meaningful order on a {@code BOOL} column. */
        GTE,
        /** {@code column LIKE ?}; applicable only to {@code STRING}/{@code TEXT} columns. */
        LIKE,
        /**
         * {@code column ILIKE ?}: {@code LIKE} ignoring letter case; applicable only to
         * {@code STRING}/{@code TEXT} columns. Carried by a {@link Comparison} only: a JSONB path
         * comparison has no case-insensitive operator, so a {@link PathComparison} never carries it.
         */
        ILIKE
    }
}

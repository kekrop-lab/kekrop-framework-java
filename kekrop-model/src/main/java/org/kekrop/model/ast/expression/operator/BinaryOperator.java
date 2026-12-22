package org.kekrop.model.ast.expression.operator;

import org.jetbrains.annotations.NotNull;

/**
 * Enumeration of binary operators (arithmetic, logical, etc.).
 */
public enum BinaryOperator {
    /** Addition operator. */
    PLUS("+"),
    /** Subtraction operator. */
    MINUS("-"),
    /** Multiplication operator. */
    MULTIPLY("*"),
    /** Division operator. */
    DIVIDE("/"),
    /** Modulo operator. */
    MODULO("%"),
    /** Logical AND operator. */
    AND("&&"),
    /** Logical OR operator. */
    OR("||"),
    /** Equality operator. */
    EQUAL("=="),
    /** Inequality operator. */
    NOT_EQUAL("!="),
    /** Greater than operator. */
    GREATER(">"),
    /** Greater than or equal operator. */
    GREATER_EQUAL(">="),
    /** Less than operator. */
    LESS("<"),
    /** Less than or equal operator. */
    LESS_EQUAL("<=");

    /**
     * The symbol representing the operator in source code.
     */
    private final String symbol;

    /**
     * Constructs a new {@code BinaryOperator} with the specified symbol.
     *
     * @param symbol the operator symbol
     */
    BinaryOperator(@NotNull String symbol) {
        this.symbol = symbol;
    }

    /**
     * Returns the symbol representing this operator.
     *
     * @return the operator symbol
     */
    @NotNull
    public String getSymbol() {
        return symbol;
    }
}

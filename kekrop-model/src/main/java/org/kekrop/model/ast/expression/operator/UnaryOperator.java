package org.kekrop.model.ast.expression.operator;

import org.jetbrains.annotations.NotNull;

/**
 * Enumeration of unary operators.
 */
public enum UnaryOperator {
    /** Logical NOT operator (!). */
    NOT("!"),
    /** Unary plus operator (+). */
    PLUS("+"),
    /** Unary minus operator (-). */
    MINUS("-"),
    /** Prefix or postfix increment operator (++). */
    INCREMENT("++"),
    /** Prefix or postfix decrement operator (--). */
    DECREMENT("--"),
    /** Bitwise complement operator (~). */
    BITWISE_COMPLEMENT("~");

    private final String symbol;

    UnaryOperator(@NotNull String symbol) {
        this.symbol = symbol;
    }

    @NotNull
    public String getSymbol() {
        return symbol;
    }
}

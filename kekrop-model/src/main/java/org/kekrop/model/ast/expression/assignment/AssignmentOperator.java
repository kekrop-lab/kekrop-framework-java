package org.kekrop.model.ast.expression.assignment;

/**
 * Represents the assignment operators in Java.
 */
public enum AssignmentOperator {
    ASSIGN("="),
    MUL_ASSIGN("*="),
    DIV_ASSIGN("/="),
    REM_ASSIGN("%="),
    PLUS_ASSIGN("+="),
    MINUS_ASSIGN("-="),
    SHL_ASSIGN("<<="),
    SHR_ASSIGN(">>="),
    USHR_ASSIGN(">>>="),
    AND_ASSIGN("&="),
    XOR_ASSIGN("^="),
    OR_ASSIGN("|=");

    private final String value;

    AssignmentOperator(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}

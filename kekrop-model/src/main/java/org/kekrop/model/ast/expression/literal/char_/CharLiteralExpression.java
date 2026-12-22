package org.kekrop.model.ast.expression.literal.char_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * An expression representing a char literal (e.g., {@code 'a'}).
 */
public final class CharLiteralExpression implements KekropExpression {
    private final char value;

    CharLiteralExpression(char value) {
        this.value = value;
    }

    public char getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CharLiteralExpression that = (CharLiteralExpression) o;
        return value == that.value;
    }

    @Override
    public int hashCode() {
        return Character.hashCode(value);
    }
}

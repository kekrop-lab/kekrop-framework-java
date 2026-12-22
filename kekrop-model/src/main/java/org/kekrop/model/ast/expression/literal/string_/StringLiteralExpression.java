package org.kekrop.model.ast.expression.literal.string_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * An expression representing a string literal (e.g., {@code "duration"}).
 */
public final class StringLiteralExpression implements KekropExpression {
    private final String value;

    StringLiteralExpression(@NotNull String value) {
        this.value = value;
    }

    @NotNull
    public String getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        StringLiteralExpression that = (StringLiteralExpression) o;
        return Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(value);
    }
}

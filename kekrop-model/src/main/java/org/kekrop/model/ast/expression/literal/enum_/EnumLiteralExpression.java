package org.kekrop.model.ast.expression.literal.enum_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * An expression representing a reference to a specific enum constant.
 */
public final class EnumLiteralExpression implements KekropExpression {
    private final KekropComplexType enumType;
    private final String enumConstantName;

    EnumLiteralExpression(@NotNull KekropComplexType enumType, @NotNull String enumConstantName) {
        this.enumType = enumType;
        this.enumConstantName = enumConstantName;
    }

    @NotNull
    public KekropComplexType getEnumType() {
        return enumType;
    }

    @NotNull
    public String getEnumConstantName() {
        return enumConstantName;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        EnumLiteralExpression that = (EnumLiteralExpression) o;
        return Objects.equals(enumType, that.enumType)
                && Objects.equals(enumConstantName, that.enumConstantName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(enumType, enumConstantName);
    }
}

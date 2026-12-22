package org.kekrop.model.ast.expression.literal.enum_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * A builder for {@link EnumLiteralExpression}.
 */
public final class EnumLiteralExpressionBuilder {
    /**
     * Constructs a new {@code EnumLiteralExpressionBuilder}.
     */
    public EnumLiteralExpressionBuilder() {}

    private KekropComplexType enumType;
    private String enumConstantName;

    @NotNull
    public EnumLiteralExpressionBuilder withEnumType(@NotNull KekropComplexType enumType) {
        this.enumType = enumType;
        return this;
    }

    @NotNull
    public EnumLiteralExpressionBuilder withEnumConstantName(@NotNull String enumConstantName) {
        this.enumConstantName = enumConstantName;
        return this;
    }

    @NotNull
    public EnumLiteralExpression build() throws KekropStructureException {
        if (enumType == null || enumConstantName == null) {
            throw new KekropStructureException("enumType and enumConstantName must be set");
        }
        // Guard against structurally invalid bytecode: the constant name must be a legal
        // Java identifier per JLS §3.8 (rejects empty, numeric, or keyword names).
        if (!KekropIdentifierUtils.isValidIdentifier(enumConstantName)) {
            throw new KekropStructureException("Invalid enum constant name: " + enumConstantName);
        }
        return new EnumLiteralExpression(enumType, enumConstantName);
    }
}

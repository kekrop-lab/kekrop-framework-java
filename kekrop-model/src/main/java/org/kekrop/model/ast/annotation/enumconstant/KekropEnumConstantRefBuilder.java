package org.kekrop.model.ast.annotation.enumconstant;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * A builder for {@link KekropEnumConstantRef}.
 * <p>
 * Mirrors {@code EnumLiteralExpressionBuilder}.
 */
public final class KekropEnumConstantRefBuilder {
    /**
     * Constructs a new {@code KekropEnumConstantRefBuilder}.
     */
    public KekropEnumConstantRefBuilder() {}

    private KekropComplexType enumType;
    private String constantName;

    /**
     * Sets the declaring enum type.
     *
     * @param enumType the enum type
     * @return this builder
     */
    @NotNull
    public KekropEnumConstantRefBuilder withEnumType(@NotNull KekropComplexType enumType) {
        this.enumType = enumType;
        return this;
    }

    /**
     * Sets the simple name of the enum constant.
     *
     * @param constantName the constant name
     * @return this builder
     */
    @NotNull
    public KekropEnumConstantRefBuilder withConstantName(@NotNull String constantName) {
        this.constantName = constantName;
        return this;
    }

    /**
     * Builds the {@link KekropEnumConstantRef}.
     *
     * @return the constructed enum-constant reference
     * @throws KekropStructureException if the enum type or constant name was not set
     */
    @NotNull
    public KekropEnumConstantRef build() throws KekropStructureException {
        if (enumType == null || constantName == null) {
            throw new KekropStructureException("enumType and constantName must be set");
        }
        // Guard against structurally invalid bytecode: the constant name must be a legal
        // Java identifier per JLS §3.8 (rejects empty, numeric, or keyword names).
        if (!KekropIdentifierUtils.isValidIdentifier(constantName)) {
            throw new KekropStructureException("Invalid enum constant name: " + constantName);
        }
        return new KekropEnumConstantRef(enumType, constantName);
    }
}

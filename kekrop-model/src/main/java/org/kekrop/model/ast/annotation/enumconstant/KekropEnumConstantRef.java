package org.kekrop.model.ast.annotation.enumconstant;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * A reference to a specific enum constant used as an annotation parameter value.
 * <p>
 * <strong>Why this is name-based, not a live {@link Enum}.</strong> An enum value read from bytecode
 * arrives as two strings — the enum type's descriptor and the constant's <em>name</em> (the JDK
 * Class-File API's {@code AnnotationValue.OfEnum}). Reconstructing the actual
 * {@code Enum<?>} object would require {@code Enum.valueOf(SomeEnum.class, name)}, i.e. classloading
 * user code — which the framework's reader is forbidden to do (it inspects everything structurally via
 * the Class-File API and never loads user types). So an enum constant is modeled the same way the bytecode carries
 * it and the same way the model already stores type names: as data, the pair {@code (enumType,
 * constantName)}. This mirrors {@code EnumLiteralExpression} but lives in the <em>structural</em>
 * annotation layer and intentionally does <strong>not</strong> implement {@code KekropExpression}
 * (the behavioral layer), keeping annotations free of any dependency on the expression tree.
 * <p>
 * Immutable post-construction; created only through {@link KekropEnumConstantRefBuilder}. See
 * BYTECODE-ANNOTATIONS-4.
 */
public final class KekropEnumConstantRef {

    /**
     * The declaring enum type (e.g. {@code java.lang.annotation.RetentionPolicy}).
     */
    @NotNull private final KekropComplexType enumType;

    /**
     * The simple name of the constant (e.g. {@code RUNTIME}).
     */
    @NotNull private final String constantName;

    /**
     * Constructs a new {@code KekropEnumConstantRef}. Package-private by the model contract: instances
     * are created only via {@link KekropEnumConstantRefBuilder}.
     *
     * @param enumType     the declaring enum type
     * @param constantName the simple name of the enum constant
     */
    KekropEnumConstantRef(@NotNull KekropComplexType enumType, @NotNull String constantName) {
        this.enumType = enumType;
        this.constantName = constantName;
    }

    /**
     * Returns the declaring enum type.
     *
     * @return the enum type
     */
    @NotNull
    public KekropComplexType getEnumType() {
        return enumType;
    }

    /**
     * Returns the simple name of the enum constant.
     *
     * @return the constant name
     */
    @NotNull
    public String getConstantName() {
        return constantName;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropEnumConstantRef that = (KekropEnumConstantRef) o;
        return Objects.equals(enumType, that.enumType)
                && Objects.equals(constantName, that.constantName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(enumType, constantName);
    }

    @Override
    public String toString() {
        return "KekropEnumConstantRef["
                + "enumType="
                + enumType
                + ", "
                + "constantName="
                + constantName
                + ']';
    }
}

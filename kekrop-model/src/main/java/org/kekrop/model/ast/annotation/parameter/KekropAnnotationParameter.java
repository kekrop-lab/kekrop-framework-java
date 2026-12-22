package org.kekrop.model.ast.annotation.parameter;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRef;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.exception.KekropWrongTypeException;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Represents a parameter value of an annotation.
 *
 */
public final class KekropAnnotationParameter {
    private final @NotNull KekropType valueType;
    private final @NotNull ReadOnlyKekropList<Object> values;

    KekropAnnotationParameter(
            @NotNull KekropType valueType, @NotNull ReadOnlyKekropList<Object> values) {
        this.valueType = valueType;
        // Seal the internal defensive copy so a downcast of the published ReadOnly view cannot
        // mutate this immutable model.
        KekropGenericList<Object> sealedValues = KekropGenericList.copyOf(values);
        sealedValues.seal();
        this.values = sealedValues;
    }

    /**
     * Returns the type of the parameter value.
     *
     * @return the value type
     */
    @NotNull
    public KekropType getValueType() {
        return valueType;
    }

    /**
     * Returns the list of values.
     *
     * @return the list of values
     */
    @NotNull
    public ReadOnlyKekropList<Object> getValues() {
        return values;
    }

    /**
     * Convenience method to get the value as a boolean.
     *
     * @return the boolean value
     * @throws KekropStructureException if the value is not a boolean
     */
    public boolean getBooleanValue() {
        Object val = getValue();
        if (!(val instanceof Boolean)) {
            throw new KekropStructureException(
                    "Annotation parameter value is not a boolean: " + val);
        }
        return (boolean) val;
    }

    /**
     * Convenience method to get the value as an enum-constant reference.
     * <p>
     * Returns the name-based {@link KekropEnumConstantRef} the model stores for an enum value — the pair
     * {@code (enumType, constantName)} — rather than a live {@code Enum<?>} object, which cannot be
     * reconstructed from bytecode without classloading user code (see {@link KekropEnumConstantRef} and
     * BYTECODE-ANNOTATIONS-4).
     *
     * @return the enum-constant reference
     * @throws KekropStructureException if the value is not a {@link KekropEnumConstantRef}
     */
    @NotNull
    public KekropEnumConstantRef getEnumConstant() {
        Object val = getValue();
        if (!(val instanceof KekropEnumConstantRef)) {
            throw new KekropStructureException(
                    "Annotation parameter value is not a KekropEnumConstantRef: " + val);
        }
        return (KekropEnumConstantRef) val;
    }

    /**
     * Convenience method for nested annotations.
     *
     * @return the nested annotation
     * @throws KekropStructureException if the value is not a KekropAnnotation
     */
    @NotNull
    public KekropAnnotation getAnnotationValue() {
        Object val = getValue();
        if (!(val instanceof KekropAnnotation)) {
            throw new KekropStructureException(
                    "Annotation parameter value is not a KekropAnnotation: " + val);
        }
        return (KekropAnnotation) val;
    }

    /**
     * Convenience method for class references (types).
     *
     * @return the type value
     * @throws KekropStructureException if the value is not a KekropType
     */
    @NotNull
    public KekropType getTypeValue() {
        Object val = getValue();
        if (!(val instanceof KekropType)) {
            throw new KekropStructureException(
                    "Annotation parameter value is not a KekropType: " + val);
        }
        return (KekropType) val;
    }

    /**
     * Returns the single value of this parameter.
     * Use this when the parameter is expected to have exactly one value.
     *
     * @return the single value
     * @throws KekropWrongTypeException if the number of values is not exactly one
     */
    @NotNull
    public Object getValue() throws KekropWrongTypeException {
        if (values.size() != 1) {
            throw new KekropWrongTypeException(
                    "Can not get single value from AnnotationParameter: " + valueType);
        }
        return values.getFirst();
    }

    /**
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object obj) {
        if (obj == this) return true;
        if (obj == null || obj.getClass() != this.getClass()) return false;
        var that = (KekropAnnotationParameter) obj;
        return Objects.equals(this.valueType, that.valueType)
                && Objects.equals(this.values, that.values);
    }

    @Override
    public int hashCode() {
        return Objects.hash(valueType, values);
    }

    @Override
    public String toString() {
        return "KekropAnnotationParameter["
                + "valueType="
                + valueType
                + ", "
                + "values="
                + values
                + ']';
    }
}

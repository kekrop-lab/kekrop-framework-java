package org.kekrop.model.ast.annotation.parameter;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRef;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.collection.list.KekropGenericList;
import org.kekrop.model.collection.list.KekropList;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Builder class for creating {@link KekropAnnotationParameter} instances.
 */
public final class KekropAnnotationParameterBuilder {
    private KekropType valueType;
    private KekropList<Object> values = (KekropList<Object>) KekropGenericList.empty();

    /**
     * Constructs an empty {@code KekropAnnotationParameterBuilder}.
     */
    public KekropAnnotationParameterBuilder() {}

    /**
     * Constructs a {@code KekropAnnotationParameterBuilder} with the specified value type.
     *
     * @param valueType the type of the parameter values
     */
    public KekropAnnotationParameterBuilder(@NotNull KekropType valueType) {
        this.valueType = valueType;
    }

    /**
     * Constructs a {@code KekropAnnotationParameterBuilder} initialized with properties
     * from the specified parameter.
     *
     * @param parameter the parameter to copy properties from
     */
    public KekropAnnotationParameterBuilder(@NotNull KekropAnnotationParameter parameter) {
        this.valueType = parameter.getValueType();
        this.values = KekropGenericList.copyOf(parameter.getValues());
    }

    /**
     * Sets the type of the parameter values.
     *
     * @param valueType the value type
     * @return this builder instance
     */
    @NotNull
    public KekropAnnotationParameterBuilder withValueType(@NotNull KekropType valueType) {
        this.valueType = valueType;
        return this;
    }

    /**
     * Adds a single value to the parameter.
     *
     * @param value the value to add
     * @return this builder instance
     */
    @NotNull
    public KekropAnnotationParameterBuilder withValue(@NotNull Object value) {
        if (this.values.isReadOnly()) {
            this.values = KekropGenericList.copyOf(this.values);
        }
        this.values.add(value);
        return this;
    }

    /**
     * Adds multiple values to the parameter.
     *
     * @param values the list of values to add
     * @return this builder instance
     */
    @NotNull
    public KekropAnnotationParameterBuilder withValues(@NotNull ReadOnlyKekropList<Object> values) {
        if (this.values.isReadOnly()) {
            this.values = KekropGenericList.copyOf(this.values);
        }
        this.values.addAll(values);
        return this;
    }

    /**
     * Builds and returns a {@code KekropAnnotationParameter} instance.
     *
     * @return the constructed parameter
     * @throws KekropStructureException if the value type is not set or values are incompatible with the type
     */
    @NotNull
    public KekropAnnotationParameter build() throws KekropStructureException {
        validate();
        return new KekropAnnotationParameter(valueType, KekropGenericList.copyOf(values));
    }

    /**
     * Validates the builder state.
     *
     * @throws KekropStructureException if the state is invalid
     */
    private void validate() throws KekropStructureException {
        if (valueType == null) {
            throw new KekropStructureException("annotation parameter value type cannot be null");
        }
        for (Object value : values) {
            validateValue(valueType, value);
        }
    }

    private void validateValue(@NotNull KekropType type, @NotNull Object value)
            throws KekropStructureException {
        switch (type) {
            case KekropSimpleType simpleType -> validateSimpleValue(simpleType, value);
            case KekropComplexType complexType -> validateComplexValue(complexType, value);
            case KekropArrayType arrayType ->
                    // Array types are handled by having multiple values in the list,
                    // where each value is of the component type.
                    // If this is reached, it means we have a nested array, which is NOT allowed in
                    // annotations.
                    throw new KekropStructureException(
                            "Nested arrays are not allowed in annotations: " + arrayType.getName());
            default -> {}
        }
    }

    private void validateSimpleValue(@NotNull KekropSimpleType type, @NotNull Object value)
            throws KekropStructureException {
        boolean valid =
                switch (type.getName()) {
                    case "boolean" -> value instanceof Boolean;
                    case "byte" -> value instanceof Byte;
                    case "char" -> value instanceof Character;
                    case "double" -> value instanceof Double;
                    case "float" -> value instanceof Float;
                    case "int" -> value instanceof Integer;
                    case "long" -> value instanceof Long;
                    case "short" -> value instanceof Short;
                    default -> false;
                };
        if (!valid) {
            throw new KekropStructureException(
                    String.format(
                            "Value '%s' (%s) is not compatible with type %s",
                            value, value.getClass().getSimpleName(), type.getName()));
        }
    }

    private void validateComplexValue(@NotNull KekropComplexType type, @NotNull Object value)
            throws KekropStructureException {
        String typeName = type.getName();
        if (typeName.equals("java.lang.String")) {
            if (!(value instanceof String)) {
                throw new KekropStructureException(
                        "Expected String value for type "
                                + typeName
                                + ", but got "
                                + value.getClass().getSimpleName());
            }
        } else if (typeName.equals("java.lang.Class")) {
            if (!(value instanceof KekropType)) {
                throw new KekropStructureException(
                        "Expected KekropType (Class reference) for type "
                                + typeName
                                + ", but got "
                                + value.getClass().getSimpleName());
            }
        } else if (value instanceof KekropAnnotation annotation) {
            if (!annotation.getType().getName().equals(typeName)) {
                throw new KekropStructureException(
                        "Annotation type mismatch. Expected "
                                + typeName
                                + ", but got "
                                + annotation.getType().getName());
            }
        } else if (value instanceof KekropEnumConstantRef enumConstant) {
            // Enum values are stored name-based (type + constant name), never as a live Enum<?>,
            // because the reader must not classload user code (BYTECODE-ANNOTATIONS-4).
            if (!enumConstant.getEnumType().getName().equals(typeName)) {
                throw new KekropStructureException(
                        "Enum type mismatch. Expected "
                                + typeName
                                + ", but got "
                                + enumConstant.getEnumType().getName());
            }
        }
    }
}

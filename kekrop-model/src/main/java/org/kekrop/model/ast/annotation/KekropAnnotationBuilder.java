package org.kekrop.model.ast.annotation;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder;
import org.kekrop.model.ast.annotation.parameter.map.KekropAnnotationParameterMap;
import org.kekrop.model.ast.annotation.parameter.map.ReadOnlyKekropAnnotationParameterMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.collection.list.ReadOnlyKekropList;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * Builder class for creating {@link KekropAnnotation} instances.
 */
public final class KekropAnnotationBuilder {

    /**
     * The type of the annotation.
     */
    private KekropComplexType type;

    /**
     * The parameters of the annotation as a map of names to values.
     */
    private KekropAnnotationParameterMap values = KekropAnnotationParameterMap.empty();

    /**
     * Whether the annotation is visible at runtime.
     */
    private boolean visible;

    /**
     * Constructs a new {@code KekropAnnotationBuilder} with an empty parameter map.
     */
    public KekropAnnotationBuilder() {}

    /**
     * Constructs a new {@code KekropAnnotationBuilder} for the specified annotation type.
     * By default, the annotation is considered visible.
     *
     * @param type the type of the annotation
     */
    public KekropAnnotationBuilder(@NotNull KekropComplexType type) {
        this.type = type;
        // By default, consider the annotation visible
        this.visible = true;
    }

    /**
     * Constructs a new {@code KekropAnnotationBuilder} initialized with the properties
     * of the specified annotation.
     *
     * @param annotation the annotation to copy properties from
     */
    public KekropAnnotationBuilder(@NotNull KekropAnnotation annotation) {
        this.values = KekropAnnotationParameterMap.copyOf(annotation.getValues());
        this.type = annotation.getType();
        this.visible = annotation.isVisible();
    }

    /**
     * Adds a parameter to the annotation.
     *
     * @param key       the parameter name
     * @param parameter the parameter object
     * @return this builder instance
     * @throws KekropDuplicateException if a parameter with the same name already exists
     * @throws KekropStructureException if the parameter name is invalid
     */
    @NotNull
    public KekropAnnotationBuilder withParameter(
            @NotNull String key, @NotNull KekropAnnotationParameter parameter)
            throws KekropDuplicateException, KekropStructureException {
        if (!KekropIdentifierUtils.isValidIdentifier(key)) {
            throw new KekropStructureException("Invalid annotation parameter name: " + key);
        }
        if (this.values.isReadOnly()) {
            this.values = KekropAnnotationParameterMap.copyOf(this.values);
        }
        if (values.containsKey(key)) {
            throw new KekropDuplicateException(
                    String.format("duplicate annotation value: %s", key));
        }
        values.put(key, parameter);
        return this;
    }

    /**
     * Adds a single-value parameter to the annotation.
     *
     * @param key       the parameter name
     * @param valueType the type of the value
     * @param value     the parameter value (can be a constant, a {@link KekropAnnotation}, or a {@link KekropType})
     * @return this builder instance
     * @throws KekropDuplicateException if a parameter with the same name already exists
     * @throws KekropStructureException if the parameter name is invalid
     */
    @NotNull
    public KekropAnnotationBuilder withParameter(
            @NotNull String key, @NotNull KekropType valueType, @NotNull Object value)
            throws KekropDuplicateException, KekropStructureException {
        return withParameter(
                key,
                new KekropAnnotationParameterBuilder()
                        .withValueType(valueType)
                        .withValue(value)
                        .build());
    }

    /**
     * Adds a multi-value parameter to the annotation.
     *
     * @param key       the parameter name
     * @param valueType the type of the values
     * @param values    the list of parameter values
     * @return this builder instance
     * @throws KekropDuplicateException if a parameter with the same name already exists
     * @throws KekropStructureException if the parameter name is invalid
     */
    @NotNull
    public KekropAnnotationBuilder withParameter(
            @NotNull String key,
            @NotNull KekropType valueType,
            @NotNull ReadOnlyKekropList<Object> values)
            throws KekropDuplicateException, KekropStructureException {
        return withParameter(
                key,
                new KekropAnnotationParameterBuilder()
                        .withValueType(valueType)
                        .withValues(values)
                        .build());
    }

    /**
     * Sets the visibility of the annotation.
     *
     * @param visible {@code true} if the annotation should be visible at runtime
     * @return this builder instance
     */
    public KekropAnnotationBuilder withVisible(boolean visible) {
        this.visible = visible;
        return this;
    }

    /**
     * Returns the current annotation type.
     *
     * @return the annotation type
     */
    public KekropComplexType getType() {
        return type;
    }

    /**
     * Returns a read-only view of the parameters added so far.
     *
     * @return the map of parameters
     */
    public ReadOnlyKekropAnnotationParameterMap getValues() {
        return KekropAnnotationParameterMap.copyOf(values);
    }

    /**
     * Builds and returns a {@code KekropAnnotation} instance.
     *
     * @return the constructed annotation
     * @throws KekropStructureException if the annotation type is not set
     */
    @NotNull
    public KekropAnnotation build() throws KekropStructureException {
        validate();
        KekropAnnotationParameterMap sealedValues =
                KekropAnnotationParameterMap.copyOf(this.values);
        sealedValues.seal();
        return new KekropAnnotation(type, sealedValues, visible);
    }

    /**
     * Validates the builder state.
     *
     * @throws KekropStructureException if the state is invalid
     */
    private void validate() throws KekropStructureException {
        if (type == null) {
            throw new KekropStructureException("annotation type cannot be null");
        }
        // NOTE: Exhaustive validation of mandatory parameters is not possible here
        // without access to the annotation definition.
    }
}

package org.kekrop.model.ast.method.annotationmethod;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.KekropMethodBuilder;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.KekropType;

/**
 * Builder class for creating {@link KekropAnnotationMethod} instances.
 */
public final class KekropAnnotationMethodBuilder
        extends KekropMethodBuilder<KekropAnnotationMethod, KekropAnnotationMethodBuilder> {

    /**
     * The name of the annotation element.
     */
    private String name;

    /**
     * The return type of the annotation element.
     */
    private KekropReturnType returnType;

    /**
     * The default value of the annotation element.
     */
    private KekropAnnotationParameter defaultValue;

    /**
     * Constructs a new {@code KekropAnnotationMethodBuilder} with default empty structures.
     */
    public KekropAnnotationMethodBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropAnnotationMethodBuilder} with the specified name and return type.
     *
     * @param name       the element name
     * @param returnType the return type
     */
    public KekropAnnotationMethodBuilder(
            @NotNull String name, @NotNull KekropReturnType returnType) {
        this();
        withName(name);
        withReturnType(returnType);
    }

    /**
     * Constructs a new {@code KekropAnnotationMethodBuilder} initialized with properties
     * from the specified {@code KekropAnnotationMethod}.
     *
     * @param method the method to copy properties from
     */
    public KekropAnnotationMethodBuilder(@NotNull KekropAnnotationMethod method) {
        super(method);
        this.name = method.getName();
        this.returnType = method.getReturnType();
        this.defaultValue = method.getDefaultValue();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected @NotNull KekropAnnotationMethodBuilder self() {
        return this;
    }

    /**
     * Sets the name of the annotation element.
     *
     * @param name the element name
     * @return this builder instance
     * @throws KekropStructureException if the name is invalid
     */
    @NotNull
    public KekropAnnotationMethodBuilder withName(@NotNull String name)
            throws KekropStructureException {
        if (!name.matches("^[a-zA-Z_$][a-zA-Z\\d_$]*$")) {
            throw new KekropStructureException("Invalid annotation element name: " + name);
        }
        this.name = name;
        return this;
    }

    /**
     * Sets the return type of the annotation element.
     *
     * @param returnType the return type
     * @return this builder instance
     */
    @NotNull
    public KekropAnnotationMethodBuilder withReturnType(@NotNull KekropReturnType returnType) {
        this.returnType = returnType;
        return this;
    }

    /**
     * Sets the return type of the annotation element using a raw {@link KekropType}.
     * The return type is wrapped into a {@link KekropReturnType} with an empty annotation map.
     *
     * @param returnType the return type
     * @return this builder instance
     */
    @NotNull
    public KekropAnnotationMethodBuilder withReturnType(@NotNull KekropType returnType) {
        this.returnType = new KekropReturnTypeBuilder(returnType).build();
        return this;
    }

    /**
     * Sets the default value of the annotation element.
     *
     * @param defaultValue the default value
     * @return this builder instance
     */
    @NotNull
    public KekropAnnotationMethodBuilder withDefaultValue(
            @Nullable KekropAnnotationParameter defaultValue) {
        this.defaultValue = defaultValue;
        return this;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @NotNull
    public KekropAnnotationMethod build() throws KekropStructureException {
        if (name == null) {
            throw new KekropStructureException("name is not set");
        }
        if (returnType == null) {
            throw new KekropStructureException("returnType is not set");
        }
        if (getOwnClass() == null) {
            throw new KekropStructureException("ownClass is not set");
        }

        // Defensive copies sealed before handing them to the immutable model.
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        return new KekropAnnotationMethod(
                name, returnType, defaultValue, modifiers, annotations, getOwnClass());
    }
}

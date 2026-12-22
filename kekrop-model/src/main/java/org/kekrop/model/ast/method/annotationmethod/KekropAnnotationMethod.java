package org.kekrop.model.ast.method.annotationmethod;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.returntype.KekropReturnType;

/**
 * Represents a method (element) of an annotation type.
 * <p>
 * In Java, annotation elements are methods without parameters, type parameters, or a throw clause.
 * They have a name, a return type, and can have an optional default value.
 */
public final class KekropAnnotationMethod extends KekropMethod {

    /**
     * The name of the annotation element.
     */
    @NotNull private final String name;

    /**
     * The return type of the annotation element.
     */
    @NotNull private final KekropReturnType returnType;

    /**
     * The default value of the annotation element. Can be null if no default is specified.
     */
    @Nullable private final KekropAnnotationParameter defaultValue;

    /**
     * Constructs a new {@code KekropAnnotationMethod} with the specified properties.
     *
     * @param name         the name of the element
     * @param returnType   the return type of the element
     * @param defaultValue the default value of the element (can be null)
     * @param modifierList the list of modifiers for the method
     * @param annotationMap the map of annotations for the method
     * @param ownClass     the class that owns this method
     */
    KekropAnnotationMethod(
            @NotNull String name,
            @NotNull KekropReturnType returnType,
            @Nullable KekropAnnotationParameter defaultValue,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap,
            @NotNull KekropClass<?> ownClass) {
        super(modifierList, annotationMap, ownClass);
        this.name = name;
        this.returnType = returnType;
        this.defaultValue = defaultValue;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @NotNull
    public KekropAnnotationMethodBuilder createBuilder() {
        return new KekropAnnotationMethodBuilder(this);
    }

    /**
     * Returns the name of the annotation element.
     *
     * @return the name
     */
    @NotNull
    public String getName() {
        return name;
    }

    /**
     * Returns the return type of the annotation element.
     *
     * @return the return type
     */
    @NotNull
    public KekropReturnType getReturnType() {
        return returnType;
    }

    /**
     * Returns the default value of the annotation element.
     *
     * @return the default value, or {@code null} if not specified
     */
    @Nullable
    public KekropAnnotationParameter getDefaultValue() {
        return defaultValue;
    }

    /**
     * Defines this element's own identity rather than inheriting {@link KekropMethod}'s default basis,
     * which omits the element name and would collapse distinct annotation elements together. Two
     * annotation elements are equivalent when they share the same name, return type, default value
     * and owning class.
     *
     * @param o the object to compare with
     * @return {@code true} if equivalent, {@code false} otherwise
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropAnnotationMethod that = (KekropAnnotationMethod) o;
        return Objects.equals(name, that.name)
                && Objects.equals(returnType, that.returnType)
                && Objects.equals(defaultValue, that.defaultValue)
                && Objects.equals(getOwnClass(), that.getOwnClass());
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, returnType, defaultValue, getOwnClass());
    }
}

package org.kekrop.model.ast.method;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Abstract class representing a method in the Kekrop framework.
 * This class serves as a base for different types of methods (e.g., plain methods, constructors, static initializers).
 * It encapsulates common method properties such as modifiers, annotations, and the owning class.
 */
public abstract class KekropMethod {
    /**
     * The list of modifiers associated with this method.
     */
    @NotNull private final ReadOnlyKekropModifierList modifierList;

    /**
     * The map of annotations applied to this method.
     */
    @NotNull private final ReadOnlyKekropAnnotationMap annotationMap;

    /**
     * The class to which this method belongs.
     */
    @NotNull private final KekropClass<?> ownClass;

    /**
     * Constructs a new {@code KekropMethod} with the specified properties.
     *
     * @param modifierList  the list of modifiers for the method
     * @param annotationMap the map of annotations for the method
     * @param ownClass      the class that owns this method
     */
    protected KekropMethod(
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap,
            @NotNull KekropClass<?> ownClass) {
        this.modifierList = modifierList;
        this.annotationMap = annotationMap;
        this.ownClass = ownClass;
    }

    /**
     * Creates a builder for modifying or replicating this method.
     *
     * @return a new builder instance for this method
     */
    @NotNull
    public abstract KekropMethodBuilder<?, ?> createBuilder();

    /**
     * Returns a read-only view of the method's modifiers.
     *
     * @return the list of modifiers
     */
    @NotNull
    public ReadOnlyKekropModifierList getModifierList() {
        return modifierList;
    }

    /**
     * Returns a read-only view of the method's annotations.
     *
     * @return the map of annotations
     */
    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return annotationMap;
    }

    /**
     * Returns the class that owns this method.
     *
     * @return the owning class
     */
    @NotNull
    public KekropClass<?> getOwnClass() {
        return ownClass;
    }

    /**
     * Checks if the method has an annotation of the specified type.
     *
     * @param annotationType the type of the annotation to check for
     * @return {@code true} if the annotation is present, {@code false} otherwise
     */
    public boolean hasAnnotation(@NotNull KekropComplexType annotationType) {
        return annotationMap.get(annotationType) != null;
    }

    /**
     * Provides the <em>default</em> equality basis (modifiers, annotations, owning class) shared by
     * concrete subclasses that do not declare a more specific identity. Each concrete subclass is
     * expected to override {@code equals}/{@code hashCode} to reflect its own JVM-level identity
     * (e.g. {@link KekropPlainMethod} keys on name +
     * parameters, {@link KekropConstructor} on
     * parameters + owning class). This base implementation is only the fallback for subclasses whose
     * identity is fully captured by the shared fields above.
     * <p>
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        KekropMethod that = (KekropMethod) o;
        return Objects.equals(modifierList, that.modifierList)
                && Objects.equals(annotationMap, that.annotationMap)
                && Objects.equals(ownClass, that.ownClass);
    }

    @Override
    public int hashCode() {
        return Objects.hash(modifierList, annotationMap, ownClass);
    }
}

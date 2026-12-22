package org.kekrop.model.ast.field;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Abstract class representing a field in the Kekrop framework.
 */
public abstract class KekropField extends KekropVariable {

    /**
     * Constructs a new {@code KekropField} with the specified properties.
     *
     * @param type          the type of the field
     * @param name          the name of the field
     * @param modifierList  the list of modifiers for the field
     * @param annotationMap the map of annotations for the field
     */
    protected KekropField(
            @NotNull KekropType type,
            @NotNull String name,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        super(type, name, modifierList, annotationMap);
    }

    /**
     * Checks if the field has an annotation of the specified type.
     *
     * @param annotationType the type of the annotation to check for
     * @return {@code true} if the annotation is present, {@code false} otherwise
     */
    public boolean hasAnnotation(@NotNull KekropComplexType annotationType) {
        return getAnnotationMap().get(annotationType) != null;
    }

    /**
     * Checks if the field is static.
     *
     * @return {@code true} if the field is static, {@code false} otherwise
     */
    public boolean isStatic() {
        return getModifierList().contains(KekropModifier.STATIC);
    }
}

package org.kekrop.model.ast.field.methodparam;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.field.KekropVariable;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a method parameter in the Kekrop framework.
 */
public final class KekropMethodParameter extends KekropVariable {

    /**
     * Constructs a new {@code KekropMethodParameter} with the specified properties.
     *
     * @param type          the parameter type
     * @param name          the parameter name
     * @param modifierList  the list of modifiers
     * @param annotationMap the map of annotations
     */
    KekropMethodParameter(
            @NotNull KekropType type,
            @NotNull String name,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        super(type, name, modifierList, annotationMap);
    }
}

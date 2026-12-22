package org.kekrop.model.ast.field.localvar;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a local variable in the Kekrop framework.
 */
public final class KekropLocalVariable extends KekropField {

    /**
     * Constructs a new {@code KekropLocalVariable} with the specified properties.
     *
     * @param type          the variable type
     * @param name          the variable name
     * @param modifierList  the list of modifiers
     * @param annotationMap the map of annotations
     */
    KekropLocalVariable(
            @NotNull KekropType type,
            @NotNull String name,
            @NotNull KekropModifierList modifierList,
            @NotNull KekropAnnotationMap annotationMap) {
        super(type, name, modifierList, annotationMap);
    }
}

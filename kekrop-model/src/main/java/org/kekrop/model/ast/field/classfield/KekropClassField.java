package org.kekrop.model.ast.field.classfield;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a class field (member field) in the Kekrop framework.
 */
public final class KekropClassField extends KekropField {

    /**
     * The initial value assigned to the field, if any.
     */
    @Nullable private final KekropExpression initialValue;

    /**
     * Constructs a new {@code KekropClassField} with the specified properties.
     *
     * @param type           the type of the field
     * @param name           the field name
     * @param modifierList   the list of field modifiers
     * @param annotationList the map of annotations applied to the field
     * @param initialValue   the initial value expression, or {@code null} if none
     */
    KekropClassField(
            @NotNull KekropType type,
            @NotNull String name,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropAnnotationMap annotationList,
            @Nullable KekropExpression initialValue) {
        super(type, name, modifierList, annotationList);
        this.initialValue = initialValue;
    }

    /**
     * Returns the initial value of the field, if present.
     *
     * @return the initial value expression, or {@code null} if none
     */
    @Nullable
    public KekropExpression getInitialValue() {
        return initialValue;
    }
}

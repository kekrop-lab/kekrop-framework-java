package org.kekrop.model.ast.field.recordcomponent;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a record component in a Java record.
 * Record components are part of the record's state and automatically
 * generate fields and accessor methods.
 */
public final class KekropRecordComponent extends KekropField {

    /**
     * The modifier set shared by every record component ({@code private final}).
     * Record components are always implicitly {@code private final}, so a single shared
     * instance is reused across all components instead of allocating a new list each time.
     */
    private static final ReadOnlyKekropModifierList DEFAULT_MODIFIERS = createDefaultModifierList();

    /**
     * Constructs a new {@code KekropRecordComponent}.
     *
     * @param type           the type of the component
     * @param name           the name of the component
     * @param annotationMap  the annotations applied to the component
     */
    KekropRecordComponent(
            @NotNull KekropType type,
            @NotNull String name,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        // Record components are part of a record's state declaration.
        // Although they generate final private fields, the component itself
        // is a higher-level construct in the Java language.
        super(type, name, DEFAULT_MODIFIERS, annotationMap);
    }

    private static ReadOnlyKekropModifierList createDefaultModifierList() {
        KekropModifierList list = KekropModifierList.of(AccessLevel.PRIVATE);
        list.add(KekropModifier.FINAL);
        // Seal the shared static: it is returned as-is by getModifierList() to every record
        // component,
        // so without sealing a single caller could downcast and mutate the modifier set
        // process-wide.
        list.seal();
        return list;
    }
}

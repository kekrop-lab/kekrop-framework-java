package org.kekrop.model.ast.class_.annotation;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropPermittedSubclassList;
import org.kekrop.model.ast.class_.map.ReadOnlyKekropClassMap;
import org.kekrop.model.ast.field.map.KekropFieldMap;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethod;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Represents an annotation type (as a class) in the Kekrop framework.
 */
public final class KekropAnnotationClass extends KekropClass<KekropAnnotationMethod> {

    /**
     * Constructs a new {@code KekropAnnotationClass} with the specified properties.
     *
     * @param type           the complex type of the annotation
     * @param modifierList  the list of modifiers for the annotation
     * @param methodList    the list of methods (annotation parameters)
     * @param annotationMap  the map of annotations for the annotation class
     * @param declaringClass the class that declares this annotation class (can be null)
     * @param nestedClassMap the map of nested classes
     * @param permittedSubclassList the list of permitted subclasses
     */
    KekropAnnotationClass(
            @NotNull KekropComplexType type,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropMethodList<KekropAnnotationMethod> methodList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap,
            @Nullable KekropClass<?> declaringClass,
            @NotNull ReadOnlyKekropClassMap nestedClassMap,
            @NotNull ReadOnlyKekropPermittedSubclassList permittedSubclassList,
            @Nullable KekropModule module) {
        super(
                type,
                modifierList,
                methodList,
                annotationMap,
                KekropFieldMap.empty(),
                declaringClass,
                nestedClassMap,
                permittedSubclassList,
                module);
    }

    /**
     * Creates a builder for modifying or replicating this annotation type.
     *
     * @return a new builder instance for this annotation type
     */
    @Override
    @NotNull
    public KekropAnnotationClassBuilder createBuilder() {
        return new KekropAnnotationClassBuilder(this);
    }
}

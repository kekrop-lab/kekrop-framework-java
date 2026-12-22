package org.kekrop.model.ast.class_.interface_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropClassInterfaceList;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropPermittedSubclassList;
import org.kekrop.model.ast.class_.map.ReadOnlyKekropClassMap;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.map.ReadOnlyKekropFieldMap;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * Represents an interface type in the Kekrop framework.
 */
public final class KekropInterface extends KekropClass<KekropPlainMethod> {
    /**
     * The list of type parameters for this interface.
     */
    @NotNull private final ReadOnlyKekropTypeParameterList typeParameterList;

    /**
     * The list of extended interfaces.
     */
    @NotNull private final ReadOnlyKekropClassInterfaceList interfaceList;

    /**
     * Constructs a new {@code KekropInterface} with the specified properties.
     *
     * @param type              the complex type of the interface
     * @param modifierList      the list of modifiers for the interface
     * @param methodList        the list of methods declared in the interface
     * @param typeParameterList the list of type parameters for the interface
     * @param interfaceList     the list of extended interfaces
     * @param fieldMap          the map of fields (constants) in the interface
     * @param annotationMap     the map of annotations for the interface
     * @param declaringClass    the class that declares this interface (can be null)
     * @param nestedClassMap    the map of nested classes
     * @param permittedSubclassList the list of permitted subclasses
     * @param module            the module that contains this interface (can be null)
     */
    KekropInterface(
            @NotNull KekropComplexType type,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropMethodList<KekropPlainMethod> methodList,
            @NotNull ReadOnlyKekropTypeParameterList typeParameterList,
            @NotNull ReadOnlyKekropClassInterfaceList interfaceList,
            @NotNull ReadOnlyKekropFieldMap<KekropClassField> fieldMap,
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
                fieldMap,
                declaringClass,
                nestedClassMap,
                permittedSubclassList,
                module);
        this.typeParameterList = typeParameterList;
        this.interfaceList = interfaceList;
    }

    /**
     * Creates a builder for modifying or replicating this interface.
     *
     * @return a new builder instance for this interface
     */
    @Override
    @NotNull
    public KekropInterfaceBuilder createBuilder() {
        return new KekropInterfaceBuilder(this);
    }

    /**
     * Returns a read-only view of the interface's type parameters.
     *
     * @return the list of type parameters
     */
    @NotNull
    public ReadOnlyKekropTypeParameterList getTypeParameterList() {
        return typeParameterList;
    }

    /**
     * Returns a read-only view of the extended interfaces.
     *
     * @return the list of interfaces
     */
    @NotNull
    public ReadOnlyKekropClassInterfaceList getInterfaceList() {
        return interfaceList;
    }

    /**
     * Returns a read-only view of the interface's fields (constants).
     *
     * @return the map of fields
     */
    @Override
    @NotNull
    @SuppressWarnings("unchecked")
    public ReadOnlyKekropFieldMap<KekropClassField> getFieldMap() {
        return (ReadOnlyKekropFieldMap<KekropClassField>) super.getFieldMap();
    }
}

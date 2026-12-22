package org.kekrop.model.ast.class_.enum_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.list.ReadOnlyKekropEnumConstantList;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropClassInterfaceList;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropPermittedSubclassList;
import org.kekrop.model.ast.class_.map.ReadOnlyKekropClassMap;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.map.ReadOnlyKekropFieldMap;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializer;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Represents an enumeration type in the Kekrop framework.
 */
public final class KekropEnum extends KekropClass<KekropPlainMethod> {
    /**
     * The list of constructors for the enumeration.
     */
    @NotNull private final ReadOnlyKekropMethodList<KekropConstructor> constructorList;

    /**
     * The list of static initializers for the enumeration.
     */
    @NotNull private final ReadOnlyKekropMethodList<KekropStaticInitializer> staticInitializerList;

    /**
     * The list of instance initializers for the enumeration.
     */
    @NotNull
    private final ReadOnlyKekropMethodList<KekropInstanceInitializer> instanceInitializerList;

    /**
     * The list of enumeration constants.
     */
    @NotNull private final ReadOnlyKekropEnumConstantList enumConstantList;

    /**
     * The list of implemented interfaces.
     */
    @NotNull private final ReadOnlyKekropClassInterfaceList interfaceList;

    /**
     * Constructs a new {@code KekropEnum} with the specified properties.
     *
     * @param type            the complex type of the enumeration
     * @param fieldMap        the map of fields in the enumeration
     * @param methodList      the list of methods in the enumeration
     * @param constructorList the list of constructors in the enumeration
     * @param staticInitializerList the list of static initializers
     * @param instanceInitializerList the list of instance initializers
     * @param enumConstantList the list of enum constants
     * @param interfaceList   the list of implemented interfaces
     * @param modifierList    the list of modifiers for the enumeration
     * @param annotationMap   the map of annotations for the enumeration
     * @param declaringClass  the class that declares this enumeration (can be null)
     * @param nestedClassMap  the map of nested classes
     * @param permittedSubclassList the list of permitted subclasses
     * @param module          the module that contains this enumeration (can be null)
     */
    KekropEnum(
            @NotNull KekropComplexType type,
            @NotNull ReadOnlyKekropFieldMap<KekropClassField> fieldMap,
            @NotNull ReadOnlyKekropMethodList<KekropPlainMethod> methodList,
            @NotNull ReadOnlyKekropMethodList<KekropConstructor> constructorList,
            @NotNull ReadOnlyKekropMethodList<KekropStaticInitializer> staticInitializerList,
            @NotNull ReadOnlyKekropMethodList<KekropInstanceInitializer> instanceInitializerList,
            @NotNull ReadOnlyKekropEnumConstantList enumConstantList,
            @NotNull ReadOnlyKekropClassInterfaceList interfaceList,
            @NotNull ReadOnlyKekropModifierList modifierList,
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
        this.constructorList = constructorList;
        this.staticInitializerList = staticInitializerList;
        this.instanceInitializerList = instanceInitializerList;
        this.enumConstantList = enumConstantList;
        this.interfaceList = interfaceList;
    }

    /**
     * Creates a builder for modifying or replicating this enumeration.
     *
     * @return a new builder instance for this enumeration
     */
    @Override
    @NotNull
    public KekropEnumBuilder createBuilder() {
        return new KekropEnumBuilder(this);
    }

    /**
     * Returns a read-only view of the enumeration constants.
     *
     * @return the list of enum constants
     */
    @NotNull
    public ReadOnlyKekropEnumConstantList getEnumConstantList() {
        return enumConstantList;
    }

    /**
     * Returns a read-only view of the implemented interfaces.
     *
     * @return the list of interfaces
     */
    @NotNull
    public ReadOnlyKekropClassInterfaceList getInterfaceList() {
        return interfaceList;
    }

    /**
     * Returns a read-only view of the enumeration's fields.
     *
     * @return the map of fields
     */
    @Override
    @NotNull
    @SuppressWarnings("unchecked")
    public ReadOnlyKekropFieldMap<KekropClassField> getFieldMap() {
        return (ReadOnlyKekropFieldMap<KekropClassField>) super.getFieldMap();
    }

    /**
     * Returns a read-only view of the enumeration's constructors.
     *
     * @return the list of constructors
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropConstructor> getConstructorList() {
        return constructorList;
    }

    /**
     * Returns a read-only view of the enumeration's static initializers.
     *
     * @return the list of static initializers
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropStaticInitializer> getStaticInitializerList() {
        return staticInitializerList;
    }

    /**
     * Returns a read-only view of the enumeration's instance initializers.
     *
     * @return the list of instance initializers
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropInstanceInitializer> getInstanceInitializerList() {
        return instanceInitializerList;
    }
}

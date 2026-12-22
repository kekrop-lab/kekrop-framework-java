package org.kekrop.model.ast.class_.plain;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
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
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * Represents a regular Java class in the Kekrop framework.
 * Stores information about fields, constructors, methods, type parameters,
 * the superclass, and implemented interfaces.
 */
public final class KekropPlainClass extends KekropClass<KekropPlainMethod> {

    /**
     * List of constructors declared in the class.
     */
    @NotNull private final ReadOnlyKekropMethodList<KekropConstructor> constructorList;

    /**
     * List of static initializers declared in the class (static {} blocks).
     */
    @NotNull private final ReadOnlyKekropMethodList<KekropStaticInitializer> staticInitializerList;

    /**
     * List of instance initializers declared in the class ({} blocks).
     */
    @NotNull
    private final ReadOnlyKekropMethodList<KekropInstanceInitializer> instanceInitializerList;

    /**
     * List of type parameters for the class (Generics).
     */
    @NotNull private final ReadOnlyKekropTypeParameterList typeParameterList;

    /**
     * The type of the superclass.
     */
    @Nullable private final KekropComplexType superClassType;

    /**
     * List of implemented interfaces.
     */
    @NotNull private final ReadOnlyKekropClassInterfaceList interfaceList;

    /**
     * Constructs a new {@code KekropPlainClass} with the specified properties.
     *
     * @param type               the complex type of the class
     * @param modifierList       the list of class modifiers
     * @param methodList         the list of plain methods
     * @param constructorList    the list of constructors
     * @param staticInitializerList the list of static initializers
     * @param instanceInitializerList the list of instance initializers
     * @param typeParameterList  the list of type parameters
     * @param superClassType     the type of the superclass (can be null)
     * @param interfaceList      the list of implemented interfaces
     * @param fieldMap           the map of fields
     * @param annotationMap      the map of annotations
     * @param declaringClass     the class that declares this class (can be null)
     * @param nestedClassMap     the map of nested classes
     * @param permittedSubclassList the list of permitted subclasses
     * @param module             the module that contains this class (can be null)
     */
    KekropPlainClass(
            @NotNull KekropComplexType type,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropMethodList<KekropPlainMethod> methodList,
            @NotNull ReadOnlyKekropMethodList<KekropConstructor> constructorList,
            @NotNull ReadOnlyKekropMethodList<KekropStaticInitializer> staticInitializerList,
            @NotNull ReadOnlyKekropMethodList<KekropInstanceInitializer> instanceInitializerList,
            @NotNull ReadOnlyKekropTypeParameterList typeParameterList,
            @Nullable KekropComplexType superClassType,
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
        this.constructorList = constructorList;
        this.staticInitializerList = staticInitializerList;
        this.instanceInitializerList = instanceInitializerList;
        this.typeParameterList = typeParameterList;
        this.superClassType = superClassType;
        this.interfaceList = interfaceList;
    }

    /**
     * Creates a builder for modifying or replicating this class.
     *
     * @return a new builder instance for this class
     */
    @Override
    @NotNull
    public KekropPlainClassBuilder createBuilder() {
        return new KekropPlainClassBuilder(this);
    }

    /**
     * Returns a read-only view of the fields declared in this class.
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
     * Returns a read-only view of the constructors declared in this class.
     *
     * @return the list of constructors
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropConstructor> getConstructorList() {
        return constructorList;
    }

    /**
     * Returns a read-only view of the static initializers of the class.
     *
     * @return the list of static initializers
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropStaticInitializer> getStaticInitializerList() {
        return staticInitializerList;
    }

    /**
     * Returns a read-only view of the instance initializers of the class.
     *
     * @return the list of instance initializers
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropInstanceInitializer> getInstanceInitializerList() {
        return instanceInitializerList;
    }

    /**
     * Returns a read-only view of the class's type parameters.
     *
     * @return the list of type parameters
     */
    @NotNull
    public ReadOnlyKekropTypeParameterList getTypeParameterList() {
        return typeParameterList;
    }

    /**
     * Returns the type of the superclass.
     *
     * @return the superclass type, or {@code null} (e.g., for {@code java.lang.Object})
     */
    @Nullable
    public KekropComplexType getSuperClassType() {
        return superClassType;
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
     * Returns a field by its name.
     *
     * @param name the name of the field to search for
     * @return the matching field, or {@code null} if no such field exists
     */
    @Nullable
    public KekropClassField getFieldByName(@NotNull String name) {
        return getFieldMap().get(name);
    }
}

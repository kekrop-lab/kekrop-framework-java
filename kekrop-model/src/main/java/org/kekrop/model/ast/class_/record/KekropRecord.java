package org.kekrop.model.ast.class_.record;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropClassInterfaceList;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropPermittedSubclassList;
import org.kekrop.model.ast.class_.map.ReadOnlyKekropClassMap;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.map.KekropFieldMap;
import org.kekrop.model.ast.field.map.ReadOnlyKekropFieldMap;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.field.recordcomponent.list.ReadOnlyKekropRecordComponentList;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * Represents a Java Record (JEP 395) in the Kekrop framework.
 */
public final class KekropRecord extends KekropClass<KekropPlainMethod> {

    /**
     * The implicit superclass shared by every record. Records always extend
     * {@code java.lang.Record}, so the type is computed once and reused to avoid
     * per-invocation allocation on a getter that may be called per bytecode traversal.
     */
    private static final KekropComplexType SUPER_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Record").build();

    /**
     * The list of record components.
     */
    @NotNull private final ReadOnlyKekropRecordComponentList recordComponents;

    /**
     * The list of implemented interfaces.
     */
    @NotNull private final ReadOnlyKekropClassInterfaceList interfaceList;

    /**
     * The constructors of the record (canonical/compact, or an explicit overload) — a compiled record
     * always carries at least one.
     */
    @NotNull private final ReadOnlyKekropMethodList<KekropConstructor> constructorList;

    /**
     * The static initializers ({@code static {}} blocks) of the record.
     */
    @NotNull private final ReadOnlyKekropMethodList<KekropStaticInitializer> staticInitializerList;

    /**
     * The record's own {@code static} fields — the one field shape a record may declare
     * beyond its components (JLS §8.10.3). A record component's implicit backing field is NOT stored
     * here; it lives in {@link #recordComponents} and is derived into {@link #getFieldMap()}.
     */
    @NotNull private final ReadOnlyKekropFieldMap<KekropClassField> staticFieldMap;

    /**
     * The list of type parameters (generics) of the record — e.g. the
     * {@code T} of {@code record Box<T>(T value)}.
     */
    @NotNull private final ReadOnlyKekropTypeParameterList typeParameterList;

    /**
     * Constructs a new {@code KekropRecord} with the specified properties.
     *
     * @param type               the complex type of the record
     * @param modifierList       the list of record modifiers
     * @param methodList         the list of methods (including accessors)
     * @param annotationMap      the map of annotations
     * @param declaringClass     the class that declares this record (can be null)
     * @param nestedClassMap     the map of nested classes
     * @param permittedSubclassList the list of permitted subclasses
     * @param recordComponents   the list of record components
     * @param interfaceList     the list of implemented interfaces
     * @param constructorList    the list of constructors
     * @param staticInitializerList the list of static initializers
     * @param staticFieldMap     the map of the record's own static fields
     * @param typeParameterList  the list of type parameters
     * @param module            the module that contains this record (can be null)
     */
    KekropRecord(
            @NotNull KekropComplexType type,
            @NotNull ReadOnlyKekropModifierList modifierList,
            @NotNull ReadOnlyKekropMethodList<KekropPlainMethod> methodList,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap,
            @Nullable KekropClass<?> declaringClass,
            @NotNull ReadOnlyKekropClassMap nestedClassMap,
            @NotNull ReadOnlyKekropPermittedSubclassList permittedSubclassList,
            @NotNull ReadOnlyKekropRecordComponentList recordComponents,
            @NotNull ReadOnlyKekropClassInterfaceList interfaceList,
            @NotNull ReadOnlyKekropMethodList<KekropConstructor> constructorList,
            @NotNull ReadOnlyKekropMethodList<KekropStaticInitializer> staticInitializerList,
            @NotNull ReadOnlyKekropFieldMap<KekropClassField> staticFieldMap,
            @NotNull ReadOnlyKekropTypeParameterList typeParameterList,
            @Nullable KekropModule module) {
        super(
                type,
                modifierList,
                methodList,
                annotationMap,
                createRecordComponentMap(recordComponents),
                declaringClass,
                nestedClassMap,
                permittedSubclassList,
                module);
        this.recordComponents = recordComponents;
        this.interfaceList = interfaceList;
        this.constructorList = constructorList;
        this.staticInitializerList = staticInitializerList;
        this.staticFieldMap = staticFieldMap;
        this.typeParameterList = typeParameterList;
    }

    private static ReadOnlyKekropFieldMap<KekropRecordComponent> createRecordComponentMap(
            ReadOnlyKekropRecordComponentList recordComponents) {
        // The base class stores this map as-is and publishes it through getFieldMap(), so it must
        // be sealed before it escapes: otherwise a caller could downcast the published ReadOnly
        // view
        // back to KekropFieldMap and mutate an already-built record (real immutability hole).
        KekropFieldMap<KekropRecordComponent> map = KekropFieldMap.of();
        for (KekropRecordComponent component : recordComponents) {
            map.put(component.getName(), component);
        }
        map.seal();
        return map;
    }

    @Override
    @NotNull
    @SuppressWarnings("unchecked")
    public ReadOnlyKekropFieldMap<KekropRecordComponent> getFieldMap() {
        return (ReadOnlyKekropFieldMap<KekropRecordComponent>) super.getFieldMap();
    }

    /**
     * Returns the list of record components for this record.
     *
     * @return the record components
     */
    @NotNull
    public ReadOnlyKekropRecordComponentList getRecordComponents() {
        return recordComponents;
    }

    /**
     * Returns the list of implemented interfaces.
     *
     * @return the interfaces
     */
    @NotNull
    public ReadOnlyKekropClassInterfaceList getInterfaceList() {
        return interfaceList;
    }

    /**
     * Returns the constructors of the record.
     *
     * @return the constructors
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropConstructor> getConstructorList() {
        return constructorList;
    }

    /**
     * Returns the static initializers of the record.
     *
     * @return the static initializers
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropStaticInitializer> getStaticInitializerList() {
        return staticInitializerList;
    }

    /**
     * Returns the record's own {@code static} fields (excluding record component backing fields).
     *
     * @return the static fields
     */
    @NotNull
    public ReadOnlyKekropFieldMap<KekropClassField> getStaticFieldMap() {
        return staticFieldMap;
    }

    /**
     * Returns the type parameters of the record.
     *
     * @return the type parameters
     */
    @NotNull
    public ReadOnlyKekropTypeParameterList getTypeParameterList() {
        return typeParameterList;
    }

    /**
     * Returns the superclass type, which is always {@code java.lang.Record}.
     *
     * @return the superclass type
     */
    @NotNull
    public KekropComplexType getSuperClassType() {
        return SUPER_TYPE;
    }

    @Override
    @NotNull
    public KekropRecordBuilder createBuilder() {
        return new KekropRecordBuilder(this);
    }
}

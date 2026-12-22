package org.kekrop.model.ast.class_.record;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.list.KekropClassInterfaceList;
import org.kekrop.model.ast.class_.list.KekropPermittedSubclassList;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropClassInterfaceList;
import org.kekrop.model.ast.class_.map.KekropClassMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.map.KekropFieldMap;
import org.kekrop.model.ast.field.map.ReadOnlyKekropFieldMap;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.field.recordcomponent.list.KekropRecordComponentList;
import org.kekrop.model.ast.field.recordcomponent.list.ReadOnlyKekropRecordComponentList;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.list.KekropMethodList;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.list.KekropTypeParameterList;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * A builder for creating {@link KekropRecord} instances.
 */
public final class KekropRecordBuilder
        extends KekropClassBuilder<KekropRecord, KekropPlainMethod, KekropRecordBuilder> {

    /**
     * The record components of the record.
     */
    private KekropRecordComponentList recordComponents = KekropRecordComponentList.empty();

    /**
     * The list of interfaces implemented by the record.
     */
    private KekropClassInterfaceList interfaceList = KekropClassInterfaceList.empty();

    /**
     * The constructors of the record (canonical/compact, or an explicit overload), mirroring
     * {@link org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder}'s shape — a compiled record
     * always carries at least one.
     */
    private KekropMethodList<KekropConstructor> constructorList = KekropMethodList.empty();

    /**
     * The static initializers ({@code static {}} blocks) of the record, mirroring
     * {@link org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder}'s shape.
     */
    private KekropMethodList<KekropStaticInitializer> staticInitializerList =
            KekropMethodList.empty();

    /**
     * The record's own {@code static} fields. A record component's implicit backing field
     * is NOT stored here — it lives in {@link #recordComponents} and is derived into
     * {@link KekropRecord#getFieldMap()}. JLS §8.10.3 forbids a record from declaring an extra
     * <em>instance</em> field, so every entry here is enforced to carry
     * {@link KekropModifier#STATIC} by {@link #withStaticField(KekropClassField)}.
     */
    private KekropFieldMap<KekropClassField> staticFieldMap = KekropFieldMap.empty();

    /**
     * The list of type parameters (generics) of the record, mirroring
     * {@link org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder}'s shape — a generic record
     * (e.g. {@code record Box<T>(T value)}) declares its own formals exactly like a generic class does.
     */
    private KekropTypeParameterList typeParameterList = KekropTypeParameterList.empty();

    /**
     * Constructs a new {@code KekropRecordBuilder} with default empty collections.
     */
    public KekropRecordBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropRecordBuilder} with the specified qualified name.
     *
     * @param name the fully qualified name of the record
     */
    public KekropRecordBuilder(@NotNull String name) {
        super(name);
    }

    /**
     * Constructs a new {@code KekropRecordBuilder} based on an existing {@link KekropRecord}.
     *
     * @param kekropRecord the existing record instance to copy from
     */
    public KekropRecordBuilder(@NotNull KekropRecord kekropRecord) {
        super(kekropRecord);
        this.recordComponents =
                kekropRecord.getRecordComponents().isEmpty()
                        ? KekropRecordComponentList.empty()
                        : KekropRecordComponentList.copyOf(kekropRecord.getRecordComponents());
        this.interfaceList =
                kekropRecord.getInterfaceList().isEmpty()
                        ? KekropClassInterfaceList.empty()
                        : KekropClassInterfaceList.copyOf(kekropRecord.getInterfaceList());
        this.constructorList =
                kekropRecord.getConstructorList().isEmpty()
                        ? KekropMethodList.empty()
                        : KekropMethodList.copyOf(kekropRecord.getConstructorList());
        this.staticInitializerList =
                kekropRecord.getStaticInitializerList().isEmpty()
                        ? KekropMethodList.empty()
                        : KekropMethodList.copyOf(kekropRecord.getStaticInitializerList());
        this.staticFieldMap =
                kekropRecord.getStaticFieldMap().isEmpty()
                        ? KekropFieldMap.empty()
                        : KekropFieldMap.copyOf(kekropRecord.getStaticFieldMap());
        this.typeParameterList =
                kekropRecord.getTypeParameterList().isEmpty()
                        ? KekropTypeParameterList.empty()
                        : KekropTypeParameterList.copyOf(kekropRecord.getTypeParameterList());
    }

    /**
     * Adds a record component to the record.
     * <p>
     * JLS §8.10.3 forbids a record from declaring a field — {@code static} included — that shares a
     * component's name, so this is rejected symmetrically with {@link #withStaticField(KekropClassField)}:
     * whichever of the two is added second sees the collision (a static field already added under this
     * name, or a component about to be added under a name already held by one).
     *
     * @param component the record component to add
     * @return this builder instance
     * @throws KekropDuplicateException if a record component with the same name already exists
     * @throws KekropStructureException if a static field with the same name already exists
     */
    @NotNull
    public KekropRecordBuilder withRecordComponent(@NotNull KekropRecordComponent component)
            throws KekropDuplicateException, KekropStructureException {
        markMutated();
        if (this.staticFieldMap.containsKey(component.getName())) {
            throw new KekropStructureException(
                    "Record "
                            + getQName()
                            + " cannot declare record component '"
                            + component.getName()
                            + "': a static field with the same name already exists (JLS 8.10.3"
                            + " forbids a record field, static or not, from sharing a component's name)");
        }
        if (this.recordComponents.isReadOnly()) {
            this.recordComponents = KekropRecordComponentList.of();
        }
        this.recordComponents.add(component);
        return this;
    }

    /**
     * Adds an interface implemented by the record.
     *
     * @param interfaceType the interface type to add
     * @return this builder instance
     * @throws KekropDuplicateException if the interface is already implemented
     */
    @NotNull
    public KekropRecordBuilder withInterface(@NotNull KekropComplexType interfaceType)
            throws KekropDuplicateException {
        markMutated();
        if (this.interfaceList.isReadOnly()) {
            this.interfaceList = KekropClassInterfaceList.of();
        }
        if (interfaceList.contains(interfaceType)) {
            throw new KekropDuplicateException(
                    "Interface "
                            + interfaceType.getName()
                            + " already implemented by record "
                            + getQName());
        }
        interfaceList.add(interfaceType);
        return this;
    }

    /**
     * Adds a constructor to the record: the canonical/compact constructor every compiled
     * record carries, or an explicit overload — with the same body representation a plain class's
     * constructor uses (an opaque read body, or a generated AST one).
     *
     * @param constructor the constructor to add
     * @return this builder instance
     * @throws KekropDuplicateException if a constructor with the same parameter list already exists
     */
    @NotNull
    public KekropRecordBuilder withConstructor(@NotNull KekropConstructor constructor)
            throws KekropDuplicateException {
        markMutated();
        if (this.constructorList.isReadOnly()) {
            this.constructorList = KekropMethodList.copyOf(this.constructorList);
        }
        if (constructorList.contains(constructor)) {
            throw new KekropDuplicateException(
                    "Constructor with such parameters already exists in record " + getQName());
        }
        constructorList.add(constructor);
        return this;
    }

    /**
     * Adds a static initializer ({@code static {}} block) to the record, mirroring
     * {@link org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder#withStaticInitializer}.
     *
     * @param staticInitializer the static initializer to add
     * @return this builder instance
     */
    @NotNull
    public KekropRecordBuilder withStaticInitializer(
            @NotNull KekropStaticInitializer staticInitializer) {
        markMutated();
        if (this.staticInitializerList.isReadOnly()) {
            this.staticInitializerList = KekropMethodList.copyOf(this.staticInitializerList);
        }
        this.staticInitializerList.add(staticInitializer);
        return this;
    }

    /**
     * Adds a {@code static} field to the record — the one field shape a record may declare
     * beyond its components. JLS §8.10.3 forbids an extra <em>instance</em> field on a record, so
     * {@code field} is rejected outright unless it carries {@link KekropModifier#STATIC}; this keeps the
     * constraint enforced regardless of how the caller assembled {@code field}. The same JLS rule also
     * forbids a {@code static} field from sharing a component's name — rejected symmetrically with
     * {@link #withRecordComponent(KekropRecordComponent)}, whichever of the two collides second.
     *
     * @param field the static field to add
     * @return this builder instance
     * @throws KekropDuplicateException if a static field with the same name already exists
     * @throws KekropStructureException if {@code field} does not carry the {@code STATIC} modifier, or if
     *                                  a record component with the same name already exists
     */
    @NotNull
    public KekropRecordBuilder withStaticField(@NotNull KekropClassField field)
            throws KekropDuplicateException, KekropStructureException {
        markMutated();
        if (!field.getModifierList().contains(KekropModifier.STATIC)) {
            throw new KekropStructureException(
                    "Record "
                            + getQName()
                            + " cannot declare instance field '"
                            + field.getName()
                            + "': JLS 8.10.3 forbids an extra instance field on a record"
                            + " (only static fields are allowed beyond the record components)");
        }
        for (KekropRecordComponent existingComponent : this.recordComponents) {
            if (existingComponent.getName().equals(field.getName())) {
                throw new KekropStructureException(
                        "Record "
                                + getQName()
                                + " cannot declare static field '"
                                + field.getName()
                                + "': a record component with the same name already exists (JLS"
                                + " 8.10.3 forbids a record field, static or not, from sharing a component's name)");
            }
        }
        if (this.staticFieldMap.isReadOnly()) {
            this.staticFieldMap = KekropFieldMap.copyOf(this.staticFieldMap);
        }
        if (staticFieldMap.containsKey(field.getName())) {
            throw new KekropDuplicateException(
                    "Static field with name "
                            + field.getName()
                            + " already exists in record "
                            + getQName());
        }
        staticFieldMap.put(field.getName(), field);
        return this;
    }

    /**
     * Adds a type parameter (generic) to the record, mirroring
     * {@link org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder#withTypeParameter}.
     *
     * @param typeParameter the type parameter to add
     * @return this builder instance
     * @throws KekropDuplicateException if a type parameter with the same name already exists
     */
    @NotNull
    public KekropRecordBuilder withTypeParameter(@NotNull KekropTypeParameter typeParameter)
            throws KekropDuplicateException {
        markMutated();
        if (this.typeParameterList.isReadOnly()) {
            this.typeParameterList = KekropTypeParameterList.of();
        }
        if (typeParameterList.contains(typeParameter)) {
            throw new KekropDuplicateException(
                    "Type parameter "
                            + typeParameter.getName()
                            + " already exists in record "
                            + getQName());
        }
        typeParameterList.add(typeParameter);
        return this;
    }

    /**
     * Returns the record components of the record.
     *
     * @return a read-only view of the record components
     */
    @NotNull
    public ReadOnlyKekropRecordComponentList getRecordComponents() {
        return KekropRecordComponentList.copyOf(recordComponents);
    }

    /**
     * Returns the type parameters of the record.
     *
     * @return a read-only view of the type parameter list
     */
    @NotNull
    public ReadOnlyKekropTypeParameterList getTypeParameterList() {
        return KekropTypeParameterList.copyOf(typeParameterList);
    }

    /**
     * Returns the constructors of the record.
     *
     * @return a read-only view of the constructor list
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropConstructor> getConstructorList() {
        return KekropMethodList.copyOf(constructorList);
    }

    /**
     * Returns the static initializers of the record.
     *
     * @return a read-only view of the static initializer list
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropStaticInitializer> getStaticInitializerList() {
        return KekropMethodList.copyOf(staticInitializerList);
    }

    /**
     * Returns the record's own {@code static} fields (excluding record component backing fields).
     *
     * @return a read-only view of the static field map
     */
    @NotNull
    public ReadOnlyKekropFieldMap<KekropClassField> getStaticFieldMap() {
        return KekropFieldMap.copyOf(staticFieldMap);
    }

    /**
     * Returns the list of implemented interfaces.
     *
     * @return a read-only view of the interface list
     */
    @NotNull
    public ReadOnlyKekropClassInterfaceList getInterfaceList() {
        return KekropClassInterfaceList.copyOf(interfaceList);
    }

    /**
     * Builds a {@link KekropRecord} instance based on the current state of the builder.
     *
     * @return the constructed record instance
     * @throws KekropStructureException if the record structure is invalid
     */
    @NotNull
    @Override
    public KekropRecord build() throws KekropStructureException {
        if (getQName() == null) {
            throw new KekropStructureException("Record must have a qname");
        }

        validate();

        // Records are implicitly final. If not set, add it.
        if (!getModifierList().contains(KekropModifier.FINAL)) {
            try {
                getMutableModifierList().add(KekropModifier.FINAL);
            } catch (KekropDuplicateException ignored) {
                // Should not happen as we checked contains
            }
        }

        // Take exactly one defensive copy of each collection and seal it before handing it to
        // the immutable model. Sealing closes the immutability hole where a caller could
        // downcast a published ReadOnly* view back to its mutable type and mutate a finished
        // model. Copies for the inherited collections are taken from the non-destructive internal
        // accessors rather than the public getters to avoid a redundant second copy without
        // de-singletonizing a shared empty collection (the implicit-FINAL mutation above already
        // went through the mutable accessor, so getModifierListInternal() reflects it).
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropMethodList<KekropPlainMethod> methods =
                KekropMethodList.copyOf(getMethodListInternal());
        methods.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        KekropClassMap nestedClasses = (KekropClassMap) getNestedClassMap();
        nestedClasses.seal();
        KekropPermittedSubclassList permittedSubclasses =
                (KekropPermittedSubclassList) getPermittedSubclassList();
        permittedSubclasses.seal();
        KekropRecordComponentList components =
                KekropRecordComponentList.copyOf(this.recordComponents);
        components.seal();
        KekropClassInterfaceList interfaces = KekropClassInterfaceList.copyOf(this.interfaceList);
        interfaces.seal();
        KekropMethodList<KekropConstructor> constructors =
                KekropMethodList.copyOf(this.constructorList);
        constructors.seal();
        KekropMethodList<KekropStaticInitializer> staticInitializers =
                KekropMethodList.copyOf(this.staticInitializerList);
        staticInitializers.seal();
        KekropFieldMap<KekropClassField> staticFields = KekropFieldMap.copyOf(this.staticFieldMap);
        staticFields.seal();
        KekropTypeParameterList typeParameters =
                KekropTypeParameterList.copyOf(this.typeParameterList);
        typeParameters.seal();

        return new KekropRecord(
                new KekropComplexTypeBuilder().withQName(getQName()).build(),
                modifiers,
                methods,
                annotations,
                getDeclaringClass(),
                nestedClasses,
                permittedSubclasses,
                components,
                interfaces,
                constructors,
                staticInitializers,
                staticFields,
                typeParameters,
                getModule());
    }
}

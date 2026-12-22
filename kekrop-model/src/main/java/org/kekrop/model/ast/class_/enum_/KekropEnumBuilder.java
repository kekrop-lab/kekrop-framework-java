package org.kekrop.model.ast.class_.enum_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.enum_.list.KekropEnumConstantList;
import org.kekrop.model.ast.class_.enum_.list.ReadOnlyKekropEnumConstantList;
import org.kekrop.model.ast.class_.list.KekropClassInterfaceList;
import org.kekrop.model.ast.class_.list.KekropPermittedSubclassList;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropClassInterfaceList;
import org.kekrop.model.ast.class_.map.KekropClassMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.map.KekropFieldMap;
import org.kekrop.model.ast.field.map.ReadOnlyKekropFieldMap;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializer;
import org.kekrop.model.ast.method.list.KekropMethodList;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Builder class for creating {@link KekropEnum} instances.
 */
public class KekropEnumBuilder
        extends KekropClassBuilder<KekropEnum, KekropPlainMethod, KekropEnumBuilder> {
    /**
     * The fields of the enumeration.
     */
    private KekropFieldMap<KekropClassField> fieldMap = KekropFieldMap.empty();

    /**
     * The list of constructors for the enumeration.
     */
    private KekropMethodList<KekropConstructor> constructorList = KekropMethodList.empty();

    /**
     * The list of static initializers for the enumeration.
     */
    private KekropMethodList<KekropStaticInitializer> staticInitializerList =
            KekropMethodList.empty();

    /**
     * The list of instance initializers for the enumeration.
     */
    private KekropMethodList<KekropInstanceInitializer> instanceInitializerList =
            KekropMethodList.empty();

    /**
     * The list of enumeration constants.
     */
    private KekropEnumConstantList enumConstantList = KekropEnumConstantList.empty();

    /**
     * The list of interfaces implemented by the enumeration.
     */
    private KekropClassInterfaceList interfaceList = KekropClassInterfaceList.empty();

    /**
     * Constructs a new {@code KekropEnumBuilder} with default empty structures.
     */
    public KekropEnumBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropEnumBuilder} with the specified qualified name.
     *
     * @param name the fully qualified name of the enumeration
     */
    public KekropEnumBuilder(@NotNull String name) {
        super(name);
    }

    /**
     * Constructs a new {@code KekropEnumBuilder} initialized with properties
     * from the specified {@code KekropEnum}.
     *
     * @param kekropClass the enumeration to copy properties from
     */
    public KekropEnumBuilder(@NotNull KekropEnum kekropClass) {
        super(kekropClass);
        this.fieldMap =
                kekropClass.getFieldMap().isEmpty()
                        ? KekropFieldMap.empty()
                        : KekropFieldMap.copyOf(kekropClass.getFieldMap());
        this.constructorList =
                kekropClass.getConstructorList().isEmpty()
                        ? KekropMethodList.empty()
                        : KekropMethodList.copyOf(kekropClass.getConstructorList());
        this.staticInitializerList =
                kekropClass.getStaticInitializerList().isEmpty()
                        ? KekropMethodList.empty()
                        : KekropMethodList.copyOf(kekropClass.getStaticInitializerList());
        this.instanceInitializerList =
                kekropClass.getInstanceInitializerList().isEmpty()
                        ? KekropMethodList.empty()
                        : KekropMethodList.copyOf(kekropClass.getInstanceInitializerList());
        this.enumConstantList =
                kekropClass.getEnumConstantList().isEmpty()
                        ? KekropEnumConstantList.empty()
                        : KekropEnumConstantList.copyOf(kekropClass.getEnumConstantList());
        this.interfaceList =
                kekropClass.getInterfaceList().isEmpty()
                        ? KekropClassInterfaceList.empty()
                        : KekropClassInterfaceList.copyOf(kekropClass.getInterfaceList());
    }

    /**
     * Adds a field to the enumeration.
     *
     * @param field the field to add
     * @return this builder instance
     * @throws KekropDuplicateException if a field with the same name already exists
     */
    @NotNull
    public KekropEnumBuilder withField(@NotNull KekropClassField field)
            throws KekropDuplicateException {
        markMutated();
        if (this.fieldMap.isReadOnly()) {
            this.fieldMap = KekropFieldMap.of();
        }
        if (fieldMap.containsKey(field.getName())) {
            throw new KekropDuplicateException(
                    "Field with name " + field.getName() + " already exists");
        }
        fieldMap.put(field.getName(), field);
        return this;
    }

    /**
     * Adds a constructor to the enumeration.
     *
     * @param constructor the constructor to add
     * @return this builder instance
     * @throws KekropDuplicateException if a constructor with the same signature already exists
     */
    @NotNull
    public KekropEnumBuilder withConstructor(@NotNull KekropConstructor constructor)
            throws KekropDuplicateException {
        markMutated();
        if (this.constructorList.isReadOnly()) {
            this.constructorList = KekropMethodList.of();
        }
        if (constructorList.contains(constructor)) {
            throw new KekropDuplicateException(
                    "Constructor with parameters "
                            + constructor.getParameterList()
                            + " already exists");
        }
        constructorList.add(constructor);
        return this;
    }

    /**
     * Adds an enumeration constant.
     *
     * @param enumConstant the enum constant to add
     * @return this builder instance
     * @throws KekropDuplicateException if a constant with the same name already exists
     */
    @NotNull
    public KekropEnumBuilder withEnumConstant(@NotNull KekropEnumConstant enumConstant)
            throws KekropDuplicateException {
        markMutated();
        if (this.enumConstantList.isReadOnly()) {
            this.enumConstantList = KekropEnumConstantList.of();
        }
        if (enumConstantList.contains(enumConstant)) {
            throw new KekropDuplicateException(
                    "Enum constant with name " + enumConstant.getName() + " already exists");
        }
        enumConstantList.add(enumConstant);
        return this;
    }

    /**
     * Adds an interface implemented by the enumeration.
     *
     * @param interfaceType the interface type to add
     * @return this builder instance
     * @throws KekropDuplicateException if the interface is already implemented
     */
    @NotNull
    public KekropEnumBuilder withInterface(@NotNull KekropComplexType interfaceType)
            throws KekropDuplicateException {
        markMutated();
        if (this.interfaceList.isReadOnly()) {
            this.interfaceList = KekropClassInterfaceList.of();
        }
        if (interfaceList.contains(interfaceType)) {
            throw new KekropDuplicateException(
                    "Enum already implements interface " + interfaceType.getName());
        }
        interfaceList.add(interfaceType);
        return this;
    }

    /**
     * Adds a static initializer to the enumeration.
     *
     * @param staticInitializer the static initializer to add
     * @return this builder instance
     */
    @NotNull
    public KekropEnumBuilder withStaticInitializer(
            @NotNull KekropStaticInitializer staticInitializer) {
        markMutated();
        if (this.staticInitializerList.isReadOnly()) {
            this.staticInitializerList = KekropMethodList.of();
        }
        this.staticInitializerList.add(staticInitializer);
        return this;
    }

    /**
     * Adds an instance initializer to the enumeration.
     *
     * @param instanceInitializer the instance initializer to add
     * @return this builder instance
     */
    @NotNull
    public KekropEnumBuilder withInstanceInitializer(
            @NotNull KekropInstanceInitializer instanceInitializer) {
        markMutated();
        if (this.instanceInitializerList.isReadOnly()) {
            this.instanceInitializerList = KekropMethodList.of();
        }
        this.instanceInitializerList.add(instanceInitializer);
        return this;
    }

    /**
     * Returns a read-only view of the fields added so far.
     *
     * @return the map of fields
     */
    @NotNull
    public ReadOnlyKekropFieldMap<KekropClassField> getFieldMap() {
        return KekropFieldMap.copyOf(fieldMap);
    }

    /**
     * Returns a read-only view of the constructors added so far.
     *
     * @return the list of constructors
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropConstructor> getConstructorList() {
        return KekropMethodList.copyOf(constructorList);
    }

    /**
     * Returns a read-only view of the static initializers added so far.
     *
     * @return the list of static initializers
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropStaticInitializer> getStaticInitializerList() {
        return KekropMethodList.copyOf(staticInitializerList);
    }

    /**
     * Returns a read-only view of the instance initializers added so far.
     *
     * @return the list of instance initializers
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropInstanceInitializer> getInstanceInitializerList() {
        return KekropMethodList.copyOf(instanceInitializerList);
    }

    /**
     * Returns a read-only view of the enum constants added so far.
     *
     * @return the list of enum constants
     */
    @NotNull
    public ReadOnlyKekropEnumConstantList getEnumConstantList() {
        return KekropEnumConstantList.copyOf(enumConstantList);
    }

    /**
     * Returns a read-only view of the interfaces added so far.
     *
     * @return the list of interfaces
     */
    @NotNull
    public ReadOnlyKekropClassInterfaceList getInterfaceList() {
        return KekropClassInterfaceList.copyOf(interfaceList);
    }

    /**
     * Builds and returns a {@code KekropEnum} instance.
     * <p>
     * Validates that the enumeration follows Java language specifications:
     * <ul>
     *   <li>Must have a qualified name.</li>
     *   <li>Cannot be ABSTRACT or FINAL.</li>
     *   <li>Constructors must be PRIVATE.</li>
     * </ul>
     *
     * @return the constructed {@code KekropEnum}
     * @throws KekropStructureException if the enum structure is invalid
     */
    @NotNull
    @Override
    public KekropEnum build() throws KekropStructureException {
        if (getQName() == null) {
            throw new KekropStructureException("Enum must have a qname");
        }

        // Check modifiers
        for (KekropModifier modifier : getModifierList()) {
            if (modifier.equals(KekropModifier.ABSTRACT) || modifier.equals(KekropModifier.FINAL)) {
                throw new KekropStructureException(
                        String.format(
                                "Modifier %s is not allowed for enum %s",
                                modifier.getValueAsString(), getQName()));
            }
        }

        // Check constructors (must be private)
        for (KekropConstructor constructor : constructorList) {
            if (!constructor.getModifierList().getAccessLevel().equals(AccessLevel.PRIVATE)) {
                throw new KekropStructureException(
                        String.format("Constructor of enum %s must be private", getQName()));
            }
        }

        validate();

        if (getModifierList().contains(KekropModifier.SEALED)) {
            throw new KekropStructureException("Enum cannot be sealed");
        }

        // Take exactly one defensive copy of each collection and seal it before handing it to
        // the immutable model. Sealing closes the immutability hole where a caller could
        // downcast a published ReadOnly* view back to its mutable type and mutate a finished
        // model. Copies for the inherited collections are taken from the non-destructive internal
        // accessors rather than the public getters to avoid a redundant second copy without
        // de-singletonizing a shared empty collection.
        KekropFieldMap<KekropClassField> fields = KekropFieldMap.copyOf(this.fieldMap);
        fields.seal();
        KekropMethodList<KekropPlainMethod> methods =
                KekropMethodList.copyOf(getMethodListInternal());
        methods.seal();
        KekropMethodList<KekropConstructor> constructors =
                KekropMethodList.copyOf(this.constructorList);
        constructors.seal();
        KekropMethodList<KekropStaticInitializer> staticInitializers =
                KekropMethodList.copyOf(this.staticInitializerList);
        staticInitializers.seal();
        KekropMethodList<KekropInstanceInitializer> instanceInitializers =
                KekropMethodList.copyOf(this.instanceInitializerList);
        instanceInitializers.seal();
        KekropEnumConstantList enumConstants = KekropEnumConstantList.copyOf(this.enumConstantList);
        enumConstants.seal();
        KekropClassInterfaceList interfaces = KekropClassInterfaceList.copyOf(this.interfaceList);
        interfaces.seal();
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        KekropClassMap nestedClasses = (KekropClassMap) getNestedClassMap();
        nestedClasses.seal();
        KekropPermittedSubclassList permittedSubclasses =
                (KekropPermittedSubclassList) getPermittedSubclassList();
        permittedSubclasses.seal();

        return new KekropEnum(
                new KekropComplexTypeBuilder().withQName(getQName()).build(),
                fields,
                methods,
                constructors,
                staticInitializers,
                instanceInitializers,
                enumConstants,
                interfaces,
                modifiers,
                annotations,
                getDeclaringClass(),
                nestedClasses,
                permittedSubclasses,
                getModule());
    }
}

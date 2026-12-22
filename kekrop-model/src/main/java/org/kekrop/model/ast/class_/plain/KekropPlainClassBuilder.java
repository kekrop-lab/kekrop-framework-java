package org.kekrop.model.ast.class_.plain;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializer;
import org.kekrop.model.ast.method.list.KekropMethodList;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.list.KekropTypeParameterList;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * A builder for creating {@link KekropPlainClass} instances.
 */
public final class KekropPlainClassBuilder
        extends KekropClassBuilder<KekropPlainClass, KekropPlainMethod, KekropPlainClassBuilder> {

    /**
     * The fields of the class.
     */
    private KekropFieldMap<KekropClassField> fieldMap = KekropFieldMap.empty();

    /**
     * The constructors of the class.
     */
    private KekropMethodList<KekropConstructor> constructorList = KekropMethodList.empty();

    /**
     * The static initializers of the class.
     */
    private KekropMethodList<KekropStaticInitializer> staticInitializerList =
            KekropMethodList.empty();

    /**
     * The instance initializers of the class.
     */
    private KekropMethodList<KekropInstanceInitializer> instanceInitializerList =
            KekropMethodList.empty();

    /**
     * The list of type parameters (generics) of the class.
     */
    private KekropTypeParameterList typeParameterList = KekropTypeParameterList.empty();

    /**
     * The superclass type.
     */
    private KekropComplexType superClassType;

    /**
     * The list of interfaces implemented by the class.
     */
    private KekropClassInterfaceList interfaceList = KekropClassInterfaceList.empty();

    /**
     * Constructs a new {@code KekropPlainClassBuilder} with default empty collections.
     */
    public KekropPlainClassBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropPlainClassBuilder} with the specified qualified name.
     *
     * @param name the fully qualified name of the class
     */
    public KekropPlainClassBuilder(@NotNull String name) {
        super(name);
    }

    /**
     * Constructs a new {@code KekropPlainClassBuilder} based on an existing {@link KekropPlainClass}.
     *
     * @param kekropPlainClass the existing plain class instance to copy from
     */
    public KekropPlainClassBuilder(@NotNull KekropPlainClass kekropPlainClass) {
        super(kekropPlainClass);
        this.fieldMap = KekropFieldMap.copyOf(kekropPlainClass.getFieldMap());
        this.constructorList = KekropMethodList.copyOf(kekropPlainClass.getConstructorList());
        this.staticInitializerList =
                KekropMethodList.copyOf(kekropPlainClass.getStaticInitializerList());
        this.instanceInitializerList =
                KekropMethodList.copyOf(kekropPlainClass.getInstanceInitializerList());
        this.typeParameterList =
                KekropTypeParameterList.copyOf(kekropPlainClass.getTypeParameterList());
        this.superClassType = kekropPlainClass.getSuperClassType();
        this.interfaceList = KekropClassInterfaceList.copyOf(kekropPlainClass.getInterfaceList());
    }

    /**
     * Adds a field to the class.
     *
     * @param field the field to add
     * @return this builder instance
     * @throws KekropDuplicateException if a field with the same name already exists
     */
    @NotNull
    public KekropPlainClassBuilder withField(@NotNull KekropClassField field)
            throws KekropDuplicateException {
        markMutated();
        if (this.fieldMap.isReadOnly()) {
            this.fieldMap = KekropFieldMap.copyOf(this.fieldMap);
        }
        if (fieldMap.containsKey(field.getName())) {
            throw new KekropDuplicateException(
                    "Field with name "
                            + field.getName()
                            + " already exists in class "
                            + getQName());
        }
        fieldMap.put(field.getName(), field);
        return this;
    }

    /**
     * Adds a constructor to the class.
     *
     * @param constructor the constructor to add
     * @return this builder instance
     * @throws KekropDuplicateException if an identical constructor already exists
     */
    @NotNull
    public KekropPlainClassBuilder withConstructor(@NotNull KekropConstructor constructor)
            throws KekropDuplicateException {
        markMutated();
        if (this.constructorList.isReadOnly()) {
            this.constructorList = KekropMethodList.copyOf(this.constructorList);
        }
        if (constructorList.contains(constructor)) {
            throw new KekropDuplicateException(
                    "Constructor with such parameters already exists in class " + getQName());
        }
        constructorList.add(constructor);
        return this;
    }

    /**
     * Adds a static initializer to the class.
     *
     * @param staticInitializer the static initializer to add
     * @return this builder instance
     */
    @NotNull
    public KekropPlainClassBuilder withStaticInitializer(
            @NotNull KekropStaticInitializer staticInitializer) {
        markMutated();
        if (this.staticInitializerList.isReadOnly()) {
            this.staticInitializerList = KekropMethodList.copyOf(this.staticInitializerList);
        }
        this.staticInitializerList.add(staticInitializer);
        return this;
    }

    /**
     * Adds an instance initializer to the class.
     *
     * @param instanceInitializer the instance initializer to add
     * @return this builder instance
     */
    @NotNull
    public KekropPlainClassBuilder withInstanceInitializer(
            @NotNull KekropInstanceInitializer instanceInitializer) {
        markMutated();
        if (this.instanceInitializerList.isReadOnly()) {
            this.instanceInitializerList = KekropMethodList.copyOf(this.instanceInitializerList);
        }
        this.instanceInitializerList.add(instanceInitializer);
        return this;
    }

    /**
     * Adds a type parameter (generic) to the class.
     *
     * @param typeParameter the type parameter to add
     * @return this builder instance
     * @throws KekropDuplicateException if a type parameter with the same name already exists
     */
    @NotNull
    public KekropPlainClassBuilder withTypeParameter(@NotNull KekropTypeParameter typeParameter)
            throws KekropDuplicateException {
        markMutated();
        if (this.typeParameterList.isReadOnly()) {
            this.typeParameterList = KekropTypeParameterList.copyOf(this.typeParameterList);
        }
        if (typeParameterList.contains(typeParameter)) {
            throw new KekropDuplicateException(
                    "Type parameter "
                            + typeParameter.getName()
                            + " already exists in class "
                            + getQName());
        }
        typeParameterList.add(typeParameter);
        return this;
    }

    /**
     * Sets the superclass for the class.
     *
     * @param superClassType the complex type of the superclass
     * @return this builder instance
     */
    @NotNull
    public KekropPlainClassBuilder withSuperClass(@Nullable KekropComplexType superClassType) {
        markMutated();
        this.superClassType = superClassType;
        return this;
    }

    /**
     * Adds an interface implemented by the class.
     *
     * @param interfaceType the complex type of the interface to add
     * @return this builder instance
     * @throws KekropDuplicateException if the interface is already in the list
     */
    @NotNull
    public KekropPlainClassBuilder withInterface(@NotNull KekropComplexType interfaceType)
            throws KekropDuplicateException {
        markMutated();
        if (this.interfaceList.isReadOnly()) {
            this.interfaceList = KekropClassInterfaceList.copyOf(this.interfaceList);
        }
        if (interfaceList.contains(interfaceType)) {
            throw new KekropDuplicateException(
                    "Interface "
                            + interfaceType.getName()
                            + " already implemented by class "
                            + getQName());
        }
        interfaceList.add(interfaceType);
        return this;
    }

    /**
     * Returns the field map of the class.
     *
     * @return a read-only view of the field map
     */
    @NotNull
    public ReadOnlyKekropFieldMap<KekropClassField> getFieldMap() {
        return KekropFieldMap.copyOf(fieldMap);
    }

    /**
     * Returns the list of constructors.
     *
     * @return a read-only view of the constructor list
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropConstructor> getConstructorList() {
        return KekropMethodList.copyOf(constructorList);
    }

    /**
     * Returns the static initializers of the class.
     *
     * @return a read-only view of the static initializer list
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropStaticInitializer> getStaticInitializerList() {
        return KekropMethodList.copyOf(staticInitializerList);
    }

    /**
     * Returns the instance initializers of the class.
     *
     * @return a read-only view of the instance initializer list
     */
    @NotNull
    public ReadOnlyKekropMethodList<KekropInstanceInitializer> getInstanceInitializerList() {
        return KekropMethodList.copyOf(instanceInitializerList);
    }

    /**
     * Returns the list of type parameters.
     *
     * @return a read-only view of the type parameter list
     */
    @NotNull
    public ReadOnlyKekropTypeParameterList getTypeParameterList() {
        return KekropTypeParameterList.copyOf(typeParameterList);
    }

    /**
     * Returns the superclass type.
     *
     * @return the superclass type, or {@code null} if not set (defaults to Object)
     */
    @Nullable
    public KekropComplexType getSuperClassType() {
        return superClassType;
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
     * Builds a {@link KekropPlainClass} instance based on the current state of the builder.
     *
     * @return the constructed plain class instance
     * @throws KekropStructureException if the class structure is invalid (e.g., missing name or incompatible modifiers)
     */
    @NotNull
    @Override
    public KekropPlainClass build() throws KekropStructureException {
        validate();

        // Take exactly one defensive copy of each collection and seal it before handing it to
        // the immutable model. Sealing closes the immutability hole where a caller could
        // downcast a published ReadOnly* view back to its mutable type and mutate a finished
        // model. Copies for the inherited collections are taken from the non-destructive internal
        // accessors rather than the public getters to avoid a redundant second copy without
        // de-singletonizing a shared empty collection.
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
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
        KekropTypeParameterList typeParameters =
                KekropTypeParameterList.copyOf(this.typeParameterList);
        typeParameters.seal();
        KekropClassInterfaceList interfaces = KekropClassInterfaceList.copyOf(this.interfaceList);
        interfaces.seal();
        KekropFieldMap<KekropClassField> fields = KekropFieldMap.copyOf(this.fieldMap);
        fields.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        // getNestedClassMap()/getPermittedSubclassList() already return a fresh defensive copy;
        // seal that copy in place instead of copying a second time.
        KekropClassMap nestedClasses = (KekropClassMap) getNestedClassMap();
        nestedClasses.seal();
        KekropPermittedSubclassList permittedSubclasses =
                (KekropPermittedSubclassList) getPermittedSubclassList();
        permittedSubclasses.seal();

        assert getQName() != null;
        return new KekropPlainClass(
                new KekropComplexTypeBuilder().withQName(getQName()).build(),
                modifiers,
                methods,
                constructors,
                staticInitializers,
                instanceInitializers,
                typeParameters,
                this.superClassType,
                interfaces,
                fields,
                annotations,
                getDeclaringClass(),
                nestedClasses,
                permittedSubclasses,
                getModule());
    }

    @Override
    protected void validate() throws KekropStructureException {
        super.validate();

        if (getQName() == null) {
            throw new KekropStructureException("Plain class must have a qname");
        }

        // Non-copying read-only accessor: validate() only reads the modifiers, so the public
        // getter's defensive copyOf would be throwaway allocation on every build().
        ReadOnlyKekropModifierList modifierList = getModifierListInternal();
        // Validate incompatible modifiers
        if (modifierList.contains(KekropModifier.ABSTRACT)
                && modifierList.contains(KekropModifier.FINAL)) {
            throw new KekropStructureException(
                    String.format("Plain class %s cannot be both ABSTRACT and FINAL", getQName()));
        }
    }
}

package org.kekrop.model.ast.class_.interface_;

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
import org.kekrop.model.ast.method.list.KekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.list.KekropTypeParameterList;
import org.kekrop.model.ast.typeparam.list.ReadOnlyKekropTypeParameterList;

/**
 * Builder class for creating {@link KekropInterface} instances.
 */
public final class KekropInterfaceBuilder
        extends KekropClassBuilder<KekropInterface, KekropPlainMethod, KekropInterfaceBuilder> {
    /**
     * The list of type parameters for the interface (generics).
     */
    private KekropTypeParameterList typeParameterList = KekropTypeParameterList.empty();

    /**
     * The list of extended interfaces.
     */
    private KekropClassInterfaceList interfaceList = KekropClassInterfaceList.empty();

    /**
     * The fields (constants) of the interface.
     */
    private KekropFieldMap<KekropClassField> fieldMap = KekropFieldMap.empty();

    /**
     * Constructs a new {@code KekropInterfaceBuilder} with default settings.
     */
    public KekropInterfaceBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropInterfaceBuilder} with the specified qualified name.
     *
     * @param name the fully qualified name of the interface
     */
    public KekropInterfaceBuilder(@NotNull String name) {
        super(name);
    }

    /**
     * Constructs a new {@code KekropInterfaceBuilder} initialized with properties
     * from the specified {@code KekropInterface}.
     *
     * @param kekropInterface the interface to copy properties from
     */
    public KekropInterfaceBuilder(@NotNull KekropInterface kekropInterface) {
        super(kekropInterface);
        this.typeParameterList =
                kekropInterface.getTypeParameterList().isEmpty()
                        ? KekropTypeParameterList.empty()
                        : KekropTypeParameterList.copyOf(kekropInterface.getTypeParameterList());
        this.interfaceList =
                kekropInterface.getInterfaceList().isEmpty()
                        ? KekropClassInterfaceList.empty()
                        : KekropClassInterfaceList.copyOf(kekropInterface.getInterfaceList());
        this.fieldMap =
                kekropInterface.getFieldMap().isEmpty()
                        ? KekropFieldMap.empty()
                        : KekropFieldMap.copyOf(kekropInterface.getFieldMap());
    }

    /**
     * Adds a type parameter (generic) to the interface.
     *
     * @param typeParameter the type parameter to add
     * @return this builder instance
     * @throws KekropDuplicateException if a type parameter with the same name already exists
     */
    @NotNull
    public KekropInterfaceBuilder withTypeParameter(@NotNull KekropTypeParameter typeParameter)
            throws KekropDuplicateException {
        markMutated();
        if (this.typeParameterList.isReadOnly()) {
            this.typeParameterList = KekropTypeParameterList.of();
        }
        if (typeParameterList.contains(typeParameter)) {
            throw new KekropDuplicateException(
                    "Type parameter " + typeParameter.getName() + " already exists");
        }
        typeParameterList.add(typeParameter);
        return this;
    }

    /**
     * Adds an extended interface.
     *
     * @param parentInterface the interface to extend
     * @return this builder instance
     * @throws KekropDuplicateException if the interface is already extended
     */
    @NotNull
    public KekropInterfaceBuilder withInterface(@NotNull KekropComplexType parentInterface)
            throws KekropDuplicateException {
        markMutated();
        if (this.interfaceList.isReadOnly()) {
            this.interfaceList = KekropClassInterfaceList.of();
        }
        if (interfaceList.contains(parentInterface)) {
            throw new KekropDuplicateException(
                    "Interface " + parentInterface.getName() + " already implemented");
        }
        interfaceList.add(parentInterface);
        return this;
    }

    /**
     * Adds a field (constant) to the interface.
     *
     * @param field the field to add
     * @return this builder instance
     * @throws KekropDuplicateException if a field with the same name already exists
     */
    @NotNull
    public KekropInterfaceBuilder withField(@NotNull KekropClassField field)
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
     * Returns a read-only view of the type parameters added so far.
     *
     * @return the list of type parameters
     */
    @NotNull
    public ReadOnlyKekropTypeParameterList getTypeParameterList() {
        return KekropTypeParameterList.copyOf(typeParameterList);
    }

    /**
     * Returns a read-only view of the extended interfaces added so far.
     *
     * @return the list of interfaces
     */
    @NotNull
    public ReadOnlyKekropClassInterfaceList getInterfaceList() {
        return KekropClassInterfaceList.copyOf(interfaceList);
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
     * Builds and returns a {@code KekropInterface} instance.
     * <p>
     * Validates that the interface follows Java language specifications:
     * <ul>
     *   <li>Must have a qualified name.</li>
     *   <li>Must have PUBLIC access level.</li>
     *   <li>No modifiers allowed except ABSTRACT (which is implicit), STRICTFP, and the sealing
     *       modifiers SEALED / NON_SEALED (a sealed interface is JLS-legal). The sealed/permitted
     *       coupling itself is enforced by the base {@code KekropClassBuilder.validate()}.</li>
     * </ul>
     *
     * @return the constructed {@code KekropInterface}
     * @throws KekropStructureException if the interface structure is invalid
     */
    @NotNull
    @Override
    public KekropInterface build() throws KekropStructureException {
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
        KekropTypeParameterList typeParameters =
                KekropTypeParameterList.copyOf(this.typeParameterList);
        typeParameters.seal();
        KekropClassInterfaceList interfaces = KekropClassInterfaceList.copyOf(this.interfaceList);
        interfaces.seal();
        KekropFieldMap<KekropClassField> fields = KekropFieldMap.copyOf(this.fieldMap);
        fields.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        KekropClassMap nestedClasses = (KekropClassMap) getNestedClassMap();
        nestedClasses.seal();
        KekropPermittedSubclassList permittedSubclasses =
                (KekropPermittedSubclassList) getPermittedSubclassList();
        permittedSubclasses.seal();

        assert getQName() != null;
        return new KekropInterface(
                new KekropComplexTypeBuilder().withQName(getQName()).build(),
                modifiers,
                methods,
                typeParameters,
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
            throw new KekropStructureException("Interface must have a qname");
        }

        ReadOnlyKekropModifierList modifierList = getModifierList();

        // Check access level
        if (!modifierList.getAccessLevel().equals(AccessLevel.PUBLIC)) {
            throw new KekropStructureException(
                    String.format("Interface %s must have PUBLIC access level", getQName()));
        }

        // Check modifiers. An interface may carry ABSTRACT (implicit) and STRICTFP, plus the
        // sealing
        // modifiers SEALED / NON_SEALED: a sealed interface (`sealed interface X permits ...`) is
        // JLS-legal and is in fact the canonical use of sealed types. The sealed/permitted coupling
        // (SEALED requires a non-empty permits list; SEALED excludes NON_SEALED and FINAL) is
        // already
        // enforced by the base KekropClassBuilder.validate(), so here we only widen the per-kind
        // whitelist to stop those two modifiers being rejected outright.
        for (KekropModifier modifier : modifierList) {
            if (!modifier.equals(KekropModifier.ABSTRACT)
                    && !modifier.equals(KekropModifier.STRICTFP)
                    && !modifier.equals(KekropModifier.SEALED)
                    && !modifier.equals(KekropModifier.NON_SEALED)) {
                throw new KekropStructureException(
                        String.format(
                                "Modifier %s is not allowed for interface %s",
                                modifier.getValueAsString(), getQName()));
            }
        }
    }
}

package org.kekrop.model.ast.class_.annotation;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.list.KekropPermittedSubclassList;
import org.kekrop.model.ast.class_.map.KekropClassMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethod;
import org.kekrop.model.ast.method.list.KekropMethodList;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Builder class for creating {@link KekropAnnotationClass} instances.
 */
public final class KekropAnnotationClassBuilder
        extends KekropClassBuilder<
                KekropAnnotationClass, KekropAnnotationMethod, KekropAnnotationClassBuilder> {

    /**
     * Constructs a new {@code KekropAnnotationClassBuilder} with default settings.
     */
    public KekropAnnotationClassBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropAnnotationClassBuilder} with the specified qualified name.
     *
     * @param name the fully qualified name of the annotation type
     */
    public KekropAnnotationClassBuilder(@NotNull String name) {
        super(name);
    }

    /**
     * Constructs a new {@code KekropAnnotationClassBuilder} initialized with properties
     * from the specified {@code KekropAnnotationClass}.
     *
     * @param kekropClass the annotation class to copy properties from
     */
    public KekropAnnotationClassBuilder(@NotNull KekropAnnotationClass kekropClass) {
        super(kekropClass);
    }

    /**
     * Adds an annotation parameter to the class.
     *
     * @param parameter the annotation parameter (method) to add
     * @return this builder instance
     * @throws KekropDuplicateException if a parameter with the same name already exists
     * @throws KekropStructureException if the parameter structure is invalid
     */
    @NotNull
    public KekropAnnotationClassBuilder withParameter(@NotNull KekropAnnotationMethod parameter)
            throws KekropDuplicateException, KekropStructureException {
        return withMethod(parameter);
    }

    /**
     * Builds and returns a {@code KekropAnnotationClass} instance.
     * <p>
     * Validates that the class follows Java annotation specifications:
     * <ul>
     *   <li>Must have a qualified name.</li>
     *   <li>Must have PUBLIC access level.</li>
     *   <li>No modifiers allowed except ABSTRACT (which is implicit).</li>
     * </ul>
     *
     * @return the constructed {@code KekropAnnotationClass}
     * @throws KekropStructureException if the annotation structure is invalid
     */
    @Override
    @NotNull
    public KekropAnnotationClass build() throws KekropStructureException {
        if (getQName() == null) {
            throw new KekropStructureException("Annotation class must have a qname");
        }

        ReadOnlyKekropModifierList modifierList = getModifierList();

        // Check access level
        if (!modifierList.getAccessLevel().equals(AccessLevel.PUBLIC)) {
            throw new KekropStructureException(
                    String.format("Annotation class %s must have PUBLIC access level", getQName()));
        }

        // Check modifiers
        for (KekropModifier modifier : modifierList) {
            if (modifier != KekropModifier.ABSTRACT) {
                throw new KekropStructureException(
                        String.format(
                                "Modifier %s is not allowed for annotation %s",
                                modifier.getValueAsString(), getQName()));
            }
        }

        validate();

        if (getModifierList().contains(KekropModifier.SEALED)) {
            throw new KekropStructureException("Annotation class cannot be sealed");
        }

        // Take exactly one defensive copy of each collection and seal it before handing it to
        // the immutable model. Sealing closes the immutability hole where a caller could
        // downcast a published ReadOnly* view back to its mutable type and mutate a finished
        // model. Copies for the inherited collections are taken from the non-destructive internal
        // accessors rather than the public getters to avoid a redundant second copy without
        // de-singletonizing a shared empty collection.
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropMethodList<KekropAnnotationMethod> methods =
                KekropMethodList.copyOf(getMethodListInternal());
        methods.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        KekropClassMap nestedClasses = (KekropClassMap) getNestedClassMap();
        nestedClasses.seal();
        KekropPermittedSubclassList permittedSubclasses =
                (KekropPermittedSubclassList) getPermittedSubclassList();
        permittedSubclasses.seal();

        return new KekropAnnotationClass(
                new KekropComplexTypeBuilder().withQName(getQName()).build(),
                modifiers,
                methods,
                annotations,
                getDeclaringClass(),
                nestedClasses,
                permittedSubclasses,
                getModule());
    }
}

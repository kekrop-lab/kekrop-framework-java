package org.kekrop.model.ast.method;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;

/**
 * Abstract builder for creating instances of {@link KekropMethod}.
 * <p>
 * This generic class provides a fluent API for defining and customizing methods.
 * It allows setting access levels, modifiers, and annotations. The
 * builder enforces certain structural constraints to ensure valid method construction.
 *
 * @param <T> The specific type of {@link KekropMethod} being built.
 * @param <B> The concrete type of the builder itself.
 */
public abstract class KekropMethodBuilder<
        T extends KekropMethod, B extends KekropMethodBuilder<T, B>> {

    /**
     * The list of modifiers for the method.
     */
    private KekropModifierList modifierList = KekropModifierList.empty();

    /**
     * The map of annotations for the method.
     */
    private KekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    /**
     * The class to which the method belongs.
     */
    private KekropClass<?> ownClass;

    /**
     * Constructs a new empty {@code KekropMethodBuilder}.
     */
    public KekropMethodBuilder() {}

    /**
     * Constructs a new {@code KekropMethodBuilder} initialized with the state of an existing method.
     *
     * @param method the method to copy the state from
     * @throws KekropStructureException if an error occurs during state copying
     */
    public KekropMethodBuilder(@NotNull T method) throws KekropStructureException {
        this.modifierList = KekropModifierList.copyOf(method.getModifierList());
        this.annotationMap = KekropAnnotationMap.copyOf(method.getAnnotationMap());
        this.ownClass = method.getOwnClass();
    }

    /**
     * Returns the builder instance itself.
     *
     * @return the current builder instance
     */
    @SuppressWarnings("unchecked")
    protected B self() {
        return (B) this;
    }

    /**
     * Sets the access level of the method.
     *
     * @param accessLevel the access level to set
     * @return the current builder instance
     * @throws KekropStructureException if the access level is incompatible with the method
     */
    @NotNull
    public B withAccessLevel(@NotNull AccessLevel accessLevel) throws KekropStructureException {
        if (this.modifierList.isReadOnly()) {
            this.modifierList = KekropModifierList.copyOf(this.modifierList);
        }
        this.modifierList.setAccessLevel(accessLevel);
        return self();
    }

    /**
     * Adds a modifier to the method.
     *
     * @param modifier the modifier to add
     * @return the current builder instance
     * @throws KekropDuplicateException if the modifier is already present
     * @throws KekropStructureException if the modifier is not suitable for the method
     */
    @NotNull
    public B withModifier(@NotNull KekropModifier modifier)
            throws KekropDuplicateException, KekropStructureException {
        if (this.modifierList.isReadOnly()) {
            this.modifierList = KekropModifierList.copyOf(this.modifierList);
        }
        try {
            this.modifierList.add(modifier);
        } catch (KekropDuplicateException ex) {
            throw new KekropDuplicateException(
                    String.format("duplicate modifier %s in method", modifier.getValueAsString()),
                    ex);
        }
        return self();
    }

    /**
     * Adds a list of modifiers to the method.
     *
     * @param modifierList the list of modifiers to add
     * @return the current builder instance
     * @throws KekropDuplicateException if any of the modifiers are already present
     * @throws KekropStructureException if any of the modifiers are not suitable for the method
     */
    @NotNull
    public B withModifiers(@NotNull ReadOnlyKekropModifierList modifierList)
            throws KekropDuplicateException, KekropStructureException {
        for (KekropModifier modifier : modifierList) {
            withModifier(modifier);
        }
        return self();
    }

    /**
     * Adds an annotation to the method.
     *
     * @param annotation the annotation to add
     * @return the current builder instance
     * @throws KekropDuplicateException if the annotation is already present
     * @throws KekropStructureException if the annotation is invalid for the method
     */
    @NotNull
    public B withAnnotation(@NotNull KekropAnnotation annotation)
            throws KekropDuplicateException, KekropStructureException {
        if (this.annotationMap.isReadOnly()) {
            this.annotationMap = KekropAnnotationMap.copyOf(this.annotationMap);
        }
        try {
            this.annotationMap.put(annotation);
        } catch (KekropDuplicateException ex) {
            throw new KekropDuplicateException(
                    String.format(
                            "duplicate annotation %s in method", annotation.getType().getName()),
                    ex);
        }
        return self();
    }

    /**
     * Builds the {@link KekropMethod} instance.
     *
     * @return the constructed method instance
     * @throws KekropStructureException if the method structure is invalid
     */
    @NotNull
    public abstract T build() throws KekropStructureException;

    /**
     * Validates the state of the builder before building the method.
     *
     * @throws KekropStructureException if the structure is invalid
     */
    protected void validate() throws KekropStructureException {
        if (ownClass == null) {
            throw new KekropStructureException("Method must have an owning class");
        }
    }

    /**
     * Returns a read-only view of the modifier list.
     *
     * @return the modifier list
     */
    @NotNull
    public ReadOnlyKekropModifierList getModifierList() {
        return KekropModifierList.copyOf(modifierList);
    }

    /**
     * Returns a read-only view of the annotation map.
     *
     * @return the annotation map
     */
    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return KekropAnnotationMap.copyOf(annotationMap);
    }

    /**
     * Sets the class that owns this method.
     *
     * @param ownClass the owning class
     * @return the current builder instance
     */
    @NotNull
    public B withOwnClass(@NotNull KekropClass<?> ownClass) {
        this.ownClass = ownClass;
        return self();
    }

    /**
     * Returns the class that owns this method.
     *
     * @return the owning class, or {@code null} if not yet assigned
     */
    @Nullable
    public KekropClass<?> getOwnClass() {
        return ownClass;
    }

    /**
     * Returns the backing modifier list without copying or de-singletonizing it.
     * <p>
     * Used by {@code build()} to take a single defensive copy for sealing. Unlike a mutable
     * accessor this never swaps a shared {@code empty()} singleton for a fresh mutable instance,
     * so {@code build()} stays allocation-free and idempotent in the common empty case (the copy
     * is made by the caller's {@code copyOf}). The result MUST be treated as read-only.
     *
     * @return the live modifier list
     */
    @NotNull
    protected ReadOnlyKekropModifierList getModifierListInternal() {
        return modifierList;
    }

    /**
     * Returns the backing annotation map without copying or de-singletonizing it.
     * <p>
     * Build-time counterpart of {@link #getModifierListInternal()} for annotations: lets
     * {@code build()} take a single defensive copy for sealing without de-singletonizing a shared
     * empty map. The result MUST be treated as read-only.
     *
     * @return the live annotation map
     */
    @NotNull
    protected ReadOnlyKekropAnnotationMap getAnnotationMapInternal() {
        return annotationMap;
    }
}

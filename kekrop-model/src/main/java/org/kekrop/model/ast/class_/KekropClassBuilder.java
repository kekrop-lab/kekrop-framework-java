package org.kekrop.model.ast.class_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.list.KekropPermittedSubclassList;
import org.kekrop.model.ast.class_.list.ReadOnlyKekropPermittedSubclassList;
import org.kekrop.model.ast.class_.map.KekropClassMap;
import org.kekrop.model.ast.class_.map.ReadOnlyKekropClassMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.list.KekropMethodList;
import org.kekrop.model.ast.method.list.ReadOnlyKekropMethodList;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * Abstract builder class for creating {@link KekropClass} instances.
 *
 * @param <T> the type of the class being built
 * @param <M> the type of methods contained in the class
 * @param <B> the type of the builder itself for method chaining
 */
public abstract class KekropClassBuilder<
        T extends KekropClass<M>, M extends KekropMethod, B extends KekropClassBuilder<T, M, B>> {
    /**
     * The fully qualified name of the class (e.g., "com.example.MyClass").
     */
    private String qName;

    /**
     * The list of modifiers for the class.
     */
    private KekropModifierList modifierList = KekropModifierList.empty();

    /**
     * The list of methods in the class.
     */
    private KekropMethodList<M> methodList = KekropMethodList.empty();

    /**
     * The map of annotations for the class.
     */
    private KekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    /**
     * The class that declares this class, if any (for nested classes).
     */
    private KekropClass<?> declaringClass;

    /**
     * The map of nested classes within this class.
     */
    private KekropClassMap nestedClassMap = KekropClassMap.empty();

    /**
     * The list of permitted subclasses for a sealed class or interface.
     */
    private KekropPermittedSubclassList permittedSubclassList = KekropPermittedSubclassList.empty();

    /**
     * The module that contains this class.
     */
    private KekropModule module;

    /**
     * Tracks whether a mutator has actually been called on this builder, as opposed to the builder
     * merely having been constructed. {@code false} for a freshly constructed builder —
     * including one built from an existing {@link KekropClass} via the copy constructor, since
     * building a builder around a model read from bytecode is not itself a mutation — and flipped to
     * {@code true} by {@link #markMutated()}, called as the first statement of every mutator.
     */
    private boolean mutated;

    /**
     * Constructs a new {@code KekropClassBuilder} with default empty lists.
     */
    public KekropClassBuilder() {}

    /**
     * Constructs a new {@code KekropClassBuilder} with the specified class name.
     *
     * @param name the fully qualified name of the class
     * @throws KekropStructureException if the name is invalid
     */
    public KekropClassBuilder(@NotNull String name) throws KekropStructureException {
        // setQName() rather than withQName(): the latter is public and overridable, and calling an
        // overridable method from a constructor lets a subclass override run against its own
        // not-yet-initialized fields ([this-escape]). Validation semantics are unchanged.
        setQName(name);
    }

    /**
     * Constructs a new {@code KekropClassBuilder} initialized with the properties
     * of the specified class.
     *
     * @param kekropClass the class to copy properties from
     */
    @SuppressWarnings("unchecked")
    public KekropClassBuilder(@NotNull T kekropClass) {
        this.qName = kekropClass.getQName();
        this.modifierList = KekropModifierList.copyOf(kekropClass.getModifierList());
        this.methodList =
                kekropClass.getDeclaredMethods().isEmpty()
                        ? (KekropMethodList<M>) KekropMethodList.empty()
                        : KekropMethodList.copyOf(kekropClass.getDeclaredMethods());
        this.annotationMap =
                kekropClass.getAnnotationMap().isEmpty()
                        ? KekropAnnotationMap.empty()
                        : KekropAnnotationMap.copyOf(kekropClass.getAnnotationMap());
        this.declaringClass = kekropClass.getDeclaringClass();
        this.module = kekropClass.getModule();
        this.nestedClassMap =
                kekropClass.getNestedClassMap().isEmpty()
                        ? KekropClassMap.empty()
                        : KekropClassMap.copyOf(kekropClass.getNestedClassMap());
        this.permittedSubclassList =
                kekropClass.getPermittedSubclassList().isEmpty()
                        ? KekropPermittedSubclassList.empty()
                        : KekropPermittedSubclassList.copyOf(
                                kekropClass.getPermittedSubclassList());
    }

    /**
     * Returns this builder instance for method chaining.
     *
     * @return this builder
     */
    @SuppressWarnings("unchecked")
    protected B self() {
        return (B) this;
    }

    /**
     * Marks this builder as mutated. Called as the first statement of every mutator on the
     * class-builder hierarchy — never from a constructor (including the copy
     * constructor) and never from {@link #build()} or {@link #validate()}, since those observe or
     * assemble state rather than mutate it on the caller's behalf.
     */
    protected final void markMutated() {
        this.mutated = true;
    }

    /**
     * Returns whether a mutator has actually been called on this builder since construction.
     * <p>
     * This is a "was a mutator called" flag, not a value-level dirty check: calling a mutator with
     * the value a field already held still marks the builder mutated (deliberate — the
     * builder has no way to compare against the original model it may have been copy-constructed
     * from without a whole-class equality this framework does not have).
     *
     * @return {@code true} if any mutator has been called on this builder, {@code false} for an
     *         untouched freshly-constructed (or copy-constructed) builder
     */
    public final boolean isMutated() {
        return mutated;
    }

    /**
     * Sets the fully qualified name of the class.
     *
     * @param qName the fully qualified name
     * @return this builder instance
     * @throws KekropStructureException if the name is invalid
     */
    @NotNull
    public B withQName(@NotNull String qName) throws KekropStructureException {
        markMutated();
        setQName(qName);
        return self();
    }

    /**
     * Holds the validation and assignment of {@link #withQName(String)} in a non-overridable form, so
     * that the {@code String} constructor can initialize the name without calling an overridable
     * method on a partially constructed subclass. The parameter is {@code @NotNull} because every caller is
     * already {@code @NotNull}; this deliberately differs from {@code KekropMap}'s {@code @Nullable}
     * null-rejection helper.
     */
    private void setQName(@NotNull String qName) throws KekropStructureException {
        if (!KekropIdentifierUtils.isValidQualifiedIdentifier(qName)) {
            throw new KekropStructureException("Invalid class name: " + qName);
        }
        this.qName = qName;
    }

    /**
     * Sets the access level of the class.
     *
     * @param accessLevel the access level to set
     * @return this builder instance
     * @throws KekropStructureException if the access level is invalid for this class type
     */
    @NotNull
    public B withAccessLevel(@NotNull AccessLevel accessLevel) throws KekropStructureException {
        markMutated();
        if (this.modifierList.isReadOnly()) {
            this.modifierList = KekropModifierList.copyOf(this.modifierList);
        }
        this.modifierList.setAccessLevel(accessLevel);
        return self();
    }

    /**
     * Adds a modifier to the class.
     *
     * @param modifier the modifier to add
     * @return this builder instance
     * @throws KekropDuplicateException if the modifier is already present
     * @throws KekropStructureException if the modifier is not allowed for this class type
     */
    @NotNull
    public B withModifier(@NotNull KekropModifier modifier)
            throws KekropDuplicateException, KekropStructureException {
        markMutated();
        if (this.modifierList.isReadOnly()) {
            this.modifierList = KekropModifierList.copyOf(this.modifierList);
        }
        try {
            this.modifierList.add(modifier);
        } catch (KekropDuplicateException ex) {
            throw new KekropDuplicateException(
                    String.format(
                            "duplicate modifier %s in class %s",
                            modifier.getValueAsString(), this.qName),
                    ex);
        }
        return self();
    }

    /**
     * Adds a method to the class.
     *
     * @param method the method to add
     * @return this builder instance
     * @throws KekropDuplicateException if a method with the same signature already exists
     * @throws KekropStructureException if the method structure is invalid
     */
    @NotNull
    public B withMethod(@NotNull M method)
            throws KekropDuplicateException, KekropStructureException {
        markMutated();
        if (this.methodList.isReadOnly()) {
            this.methodList = KekropMethodList.copyOf(this.methodList);
        }
        for (M existingMethod : this.methodList) {
            if (existingMethod.equals(method)) {
                String methodName =
                        method instanceof KekropPlainMethod
                                ? ((KekropPlainMethod) method).getName()
                                : "unknown";
                throw new KekropDuplicateException(
                        String.format("duplicate method %s in class %s", methodName, this.qName));
            }
        }
        methodList.add(method);
        return self();
    }

    /**
     * Removes a method from the class.
     * <p>
     * Structural mirror of {@link #withMethod(KekropMethod)}: the method is matched by
     * {@link Object#equals(Object) equals} and dropped from the builder's method set. This is a
     * purely structural removal — it carries no notion of the method's origin (no bytecode,
     * opacity, or relocation concept); the model stays independent of the bytecode library.
     *
     * @param method the method to remove
     * @return this builder instance
     * @throws KekropStructureException if no method in the class equals {@code method} (fail-fast,
     *         symmetric with {@link #withMethod(KekropMethod)} rejecting a duplicate)
     */
    @NotNull
    public B withoutMethod(@NotNull M method) throws KekropStructureException {
        markMutated();
        // The shared collection base exposes no element-removal, so rebuild the list from the
        // survivors and swap it in. This stays copy-on-write: the sealed/shared singleton is never
        // mutated, only a freshly allocated mutable list is published back to the field.
        KekropMethodList<M> remaining = KekropMethodList.of();
        boolean found = false;
        for (M existingMethod : this.methodList) {
            // withMethod() rejects equals-duplicates, so at most one element can match; drop the
            // first match and keep the rest.
            if (!found && existingMethod.equals(method)) {
                found = true;
                continue;
            }
            remaining.add(existingMethod);
        }
        if (!found) {
            String methodName =
                    method instanceof KekropPlainMethod
                            ? ((KekropPlainMethod) method).getName()
                            : "unknown";
            throw new KekropStructureException(
                    String.format(
                            "no such method %s to remove in class %s", methodName, this.qName));
        }
        this.methodList = remaining;
        return self();
    }

    /**
     * Adds an annotation to the class.
     *
     * @param annotation the annotation to add
     * @return this builder instance
     * @throws KekropDuplicateException if the annotation is already present
     * @throws KekropStructureException if the annotation is invalid for the class
     */
    @NotNull
    public B withAnnotation(@NotNull KekropAnnotation annotation)
            throws KekropDuplicateException, KekropStructureException {
        markMutated();
        if (this.annotationMap.isReadOnly()) {
            this.annotationMap = KekropAnnotationMap.copyOf(this.annotationMap);
        }
        try {
            this.annotationMap.put(annotation);
        } catch (KekropDuplicateException ex) {
            throw new KekropDuplicateException(
                    String.format(
                            "duplicate annotation %s in class %s",
                            annotation.getType().getName(), this.qName),
                    ex);
        }
        return self();
    }

    /**
     * Sets the class that declares this class.
     *
     * @param declaringClass the declaring class
     * @return this builder instance
     */
    @NotNull
    public B withDeclaringClass(@Nullable KekropClass<?> declaringClass) {
        markMutated();
        this.declaringClass = declaringClass;
        return self();
    }

    /**
     * Adds a nested class to this class.
     *
     * @param nestedClass the nested class to add
     * @return this builder instance
     * @throws KekropDuplicateException if a nested class with the same fully qualified name already exists
     */
    @NotNull
    public B withNestedClass(@NotNull KekropClass<?> nestedClass) throws KekropDuplicateException {
        markMutated();
        if (this.nestedClassMap.isReadOnly()) {
            this.nestedClassMap = KekropClassMap.copyOf(this.nestedClassMap);
        }
        // KekropClass.qName is set from type.getName(), so the map is keyed by the
        // fully qualified name, not the simple name.
        String qualifiedName = nestedClass.getType().getName();
        if (this.nestedClassMap.containsKey(qualifiedName)) {
            throw new KekropDuplicateException(
                    String.format(
                            "duplicate nested class %s in class %s", qualifiedName, this.qName));
        }
        this.nestedClassMap.put(qualifiedName, nestedClass);
        return self();
    }

    /**
     * Sets the module that contains this class.
     *
     * @param module the module
     * @return this builder instance
     */
    @NotNull
    public B withModule(@Nullable KekropModule module) {
        markMutated();
        this.module = module;
        return self();
    }

    /**
     * Returns the currently set fully qualified name.
     *
     * @return the class name, or {@code null} if not yet set
     */
    @Nullable
    public String getQName() {
        return qName;
    }

    /**
     * Returns a read-only view of the class's modifiers.
     *
     * @return the list of modifiers
     */
    @NotNull
    public ReadOnlyKekropModifierList getModifierList() {
        return KekropModifierList.copyOf(modifierList);
    }

    /**
     * Returns the internal modifier list without a defensive copy, intended for read-only use
     * inside validation. Unlike {@link #getModifierList()} this avoids the per-{@code build()}
     * {@code copyOf} allocation; the result MUST be treated as read-only and never mutated or
     * published.
     *
     * @return the internal modifier list
     */
    @NotNull
    protected ReadOnlyKekropModifierList getModifierListInternal() {
        return modifierList;
    }

    /**
     * Returns a read-only view of the class's methods.
     *
     * @return the list of methods
     */
    @NotNull
    public ReadOnlyKekropMethodList<M> getMethodList() {
        return KekropMethodList.copyOf(methodList);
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
     * Returns the currently set declaring class.
     *
     * @return the declaring class, or {@code null} if not yet set
     */
    @Nullable
    public KekropClass<?> getDeclaringClass() {
        return declaringClass;
    }

    /**
     * Returns the currently set module.
     *
     * @return the module, or {@code null} if not yet set
     */
    @Nullable
    public KekropModule getModule() {
        return module;
    }

    /**
     * Adds a permitted subclass to the class.
     *
     * @param type the permitted subclass type
     * @return this builder instance
     * @throws KekropDuplicateException if the subclass is already permitted
     */
    @NotNull
    public B withPermittedSubclass(@NotNull KekropComplexType type)
            throws KekropDuplicateException {
        markMutated();
        if (this.permittedSubclassList.isReadOnly()) {
            this.permittedSubclassList =
                    KekropPermittedSubclassList.copyOf(this.permittedSubclassList);
        }
        this.permittedSubclassList.add(type);
        return self();
    }

    /**
     * Adds a permitted subclass to the class.
     *
     * @param qName the fully qualified name of the permitted subclass
     * @return this builder instance
     * @throws KekropDuplicateException if the subclass is already permitted
     */
    @NotNull
    public B withPermittedSubclass(@NotNull String qName) throws KekropDuplicateException {
        return withPermittedSubclass(new KekropComplexTypeBuilder().withQName(qName).build());
    }

    /**
     * Returns the list of permitted subclasses.
     *
     * @return the list of permitted subclasses
     */
    @NotNull
    public ReadOnlyKekropPermittedSubclassList getPermittedSubclassList() {
        return KekropPermittedSubclassList.copyOf(permittedSubclassList);
    }

    /**
     * Returns the internal permitted-subclass list without a defensive copy, intended for
     * read-only use inside validation. Unlike {@link #getPermittedSubclassList()} this avoids the
     * per-{@code build()} {@code copyOf} allocation; the result MUST be treated as read-only.
     *
     * @return the internal permitted-subclass list
     */
    @NotNull
    protected ReadOnlyKekropPermittedSubclassList getPermittedSubclassListInternal() {
        return permittedSubclassList;
    }

    /**
     * Returns a read-only view of the nested class map.
     *
     * @return the nested class map
     */
    @NotNull
    public ReadOnlyKekropClassMap getNestedClassMap() {
        return KekropClassMap.copyOf(nestedClassMap);
    }

    /**
     * Returns the backing method list without copying or de-singletonizing it.
     * <p>
     * Used by {@code build()} to take a single defensive copy for sealing. Unlike a mutable
     * accessor this never swaps a shared {@code empty()} singleton for a fresh mutable instance,
     * so {@code build()} stays allocation-free and idempotent in the common empty case (the copy
     * is made by the caller's {@code copyOf}). The result MUST be treated as read-only.
     *
     * @return the live method list
     */
    @NotNull
    protected ReadOnlyKekropMethodList<M> getMethodListInternal() {
        return methodList;
    }

    /**
     * Returns a mutable view of the class's modifiers for internal use.
     * <p>
     * Retained for the genuine pre-build mutation path (e.g. {@code KekropRecordBuilder} forcing
     * the implicit {@code FINAL} modifier). Build-time copy-under-seal reads MUST instead use
     * {@link #getModifierListInternal()} to avoid de-singletonizing a shared empty list.
     *
     * @return the mutable modifier list
     */
    @NotNull
    protected KekropModifierList getMutableModifierList() {
        if (this.modifierList.isReadOnly()) {
            this.modifierList = KekropModifierList.copyOf(this.modifierList);
        }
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

    /**
     * Builds and returns a {@code KekropClass} instance.
     *
     * @return the constructed class
     * @throws KekropStructureException if the class structure is invalid
     */
    @NotNull
    public abstract T build() throws KekropStructureException;

    /**
     * Validates the structure of the class being built.
     *
     * @throws KekropStructureException if the structure is invalid
     */
    protected void validate() throws KekropStructureException {
        if (qName == null) {
            throw new KekropStructureException("Class name must be set");
        }
        if (!KekropIdentifierUtils.isValidQualifiedIdentifier(qName)) {
            throw new KekropStructureException("Invalid class name: " + qName);
        }
        // Use the non-copying internal accessors here: validate() only reads these collections, so
        // the defensive copyOf done by the public getters is pure throwaway allocation on every
        // build().
        ReadOnlyKekropModifierList modifiers = getModifierListInternal();
        ReadOnlyKekropPermittedSubclassList permittedSubclasses =
                getPermittedSubclassListInternal();
        if (modifiers.contains(KekropModifier.SEALED) && modifiers.contains(KekropModifier.FINAL)) {
            throw new KekropStructureException("Class cannot be both sealed and final");
        }
        if (modifiers.contains(KekropModifier.SEALED) && permittedSubclasses.isEmpty()) {
            throw new KekropStructureException(
                    "Sealed class must have at least one permitted subclass");
        }
        if (!modifiers.contains(KekropModifier.SEALED) && !permittedSubclasses.isEmpty()) {
            throw new KekropStructureException("Only sealed classes can have permitted subclasses");
        }
        if (modifiers.contains(KekropModifier.SEALED)
                && modifiers.contains(KekropModifier.NON_SEALED)) {
            throw new KekropStructureException("Class cannot be both sealed and non-sealed");
        }
    }
}

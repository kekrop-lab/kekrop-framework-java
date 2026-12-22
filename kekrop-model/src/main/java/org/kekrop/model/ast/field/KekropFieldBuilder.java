package org.kekrop.model.ast.field;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * Abstract builder class for creating {@link KekropField} instances.
 *
 * @param <T> the type of the field being built
 * @param <B> the type of the builder itself for method chaining
 */
public abstract class KekropFieldBuilder<
        T extends KekropVariable, B extends KekropFieldBuilder<T, B>> {

    /**
     * The name of the field.
     */
    private String name;

    /**
     * The type of the field.
     */
    private KekropType type;

    /**
     * The list of modifiers for the field.
     */
    private KekropModifierList modifierList = KekropModifierList.empty();

    /**
     * The map of annotations applied to the field.
     */
    private KekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    /**
     * Constructs a new {@code KekropFieldBuilder} with default empty settings.
     */
    public KekropFieldBuilder() {}

    /**
     * Constructs a new {@code KekropFieldBuilder} with the specified name.
     *
     * @param name the field name
     * @throws KekropStructureException if the name is invalid
     */
    public KekropFieldBuilder(@NotNull String name) throws KekropStructureException {
        this();
        // setName() rather than withName(): the latter is public and overridable, and calling an
        // overridable method from a constructor lets a subclass override run against its own
        // not-yet-initialized fields ([this-escape]). Validation semantics are unchanged.
        setName(name);
    }

    /**
     * Constructs a new {@code KekropFieldBuilder} with the specified name and type.
     *
     * @param name the field name
     * @param type the field type
     * @throws KekropStructureException if the name is invalid
     */
    public KekropFieldBuilder(@NotNull String name, @NotNull KekropType type)
            throws KekropStructureException {
        this(name);
        this.type = type;
    }

    /**
     * Constructs a new {@code KekropFieldBuilder} initialized with properties
     * from the specified field.
     *
     * @param field the field to copy properties from
     * @throws KekropStructureException if the source field structure is invalid
     */
    public KekropFieldBuilder(@NotNull T field) throws KekropStructureException {
        this.name = field.getName();
        this.type = field.getType();
        this.annotationMap = KekropAnnotationMap.copyOf(field.getAnnotationMap());
        this.modifierList = KekropModifierList.copyOf(field.getModifierList());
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
     * Sets the field name.
     *
     * @param name the field name
     * @return this builder instance
     * @throws KekropStructureException if the name is invalid
     */
    @NotNull
    public B withName(@NotNull String name) throws KekropStructureException {
        setName(name);
        return self();
    }

    /**
     * Holds the validation and assignment of {@link #withName(String)} in a non-overridable form, so
     * that the {@code String} constructor can initialize the name without calling an overridable
     * method on a partially constructed subclass. The parameter is {@code @NotNull} because every caller is
     * already {@code @NotNull}; this deliberately differs from {@code KekropMap}'s {@code @Nullable}
     * null-rejection helper.
     */
    private void setName(@NotNull String name) throws KekropStructureException {
        if (!KekropIdentifierUtils.isValidIdentifier(name)) {
            throw new KekropStructureException("Invalid identifier: " + name);
        }
        this.name = name;
    }

    /**
     * Sets the field type.
     *
     * @param type the field type
     * @return this builder instance
     * @throws KekropStructureException if the type is invalid
     */
    @NotNull
    public B withType(@NotNull KekropType type) throws KekropStructureException {
        this.type = type;
        return self();
    }

    /**
     * Sets the access level of the field.
     *
     * @param accessLevel the access level to set
     * @return this builder instance
     * @throws KekropStructureException if the access level is invalid for this field type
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
     * Adds a modifier to the field.
     *
     * @param modifier the modifier to add
     * @return this builder instance
     * @throws KekropDuplicateException if the modifier is already present
     * @throws KekropStructureException if the modifier is not allowed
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
                    String.format(
                            "duplicate modifier %s in field %s", modifier.getValueAsString(), name),
                    ex);
        }
        return self();
    }

    /**
     * Adds multiple modifiers to the field.
     *
     * @param modifierList the list of modifiers to add
     * @return this builder instance
     * @throws KekropDuplicateException if any modifier is duplicated
     * @throws KekropStructureException if any modifier is not allowed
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
     * Adds an annotation to the field.
     *
     * @param annotation the annotation to add
     * @return this builder instance
     * @throws KekropDuplicateException if an annotation of the same type already exists
     * @throws KekropStructureException if the annotation is not allowed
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
                            "duplicate annotation %s in field %s",
                            annotation.getType().getName(), name),
                    ex);
        }
        return self();
    }

    /**
     * Builds and returns a {@code KekropField} instance.
     *
     * @return the constructed field
     * @throws KekropStructureException if the field structure is invalid
     */
    @NotNull
    public abstract T build() throws KekropStructureException;

    /**
     * Validates the builder state.
     *
     * @throws KekropStructureException if the state is invalid
     */
    protected void validate() throws KekropStructureException {
        if (name == null) {
            throw new KekropStructureException("Field name must be set");
        }
        if (!KekropIdentifierUtils.isValidIdentifier(name)) {
            throw new KekropStructureException("Invalid field name: " + name);
        }
        if (type == null) {
            throw new KekropStructureException("Field type must be set");
        }
    }

    /**
     * Returns the currently set field name.
     *
     * @return the name, or {@code null} if not yet set
     */
    @Nullable
    public String getName() {
        return name;
    }

    /**
     * Returns the currently set field type.
     *
     * @return the type, or {@code null} if not yet set
     */
    @Nullable
    public KekropType getType() {
        return type;
    }

    /**
     * Returns a read-only view of the modifiers added so far.
     *
     * @return the list of modifiers
     */
    @NotNull
    public ReadOnlyKekropModifierList getModifierList() {
        return KekropModifierList.copyOf(modifierList);
    }

    /**
     * Returns a read-only view of the annotations added so far.
     *
     * @return the map of annotations
     */
    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return KekropAnnotationMap.copyOf(annotationMap);
    }

    /**
     * Returns a non-copying read-only view of the modifiers for internal reads.
     * <p>
     * Used by {@code validate()} and build-time constraint checks that only inspect the
     * modifiers: the public {@link #getModifierList()} takes a defensive {@code copyOf} that
     * would be a throwaway allocation on every build. Mirrors
     * {@code KekropClassBuilder.getModifierListInternal()}.
     *
     * @return the live modifier list
     */
    @NotNull
    protected ReadOnlyKekropModifierList getModifierListInternal() {
        return modifierList;
    }

    /**
     * Returns a non-copying read-only view of the annotations for internal reads.
     * <p>
     * Build-time counterpart of {@link #getModifierListInternal()} for annotations: lets
     * {@code build()} take a single defensive copy for sealing without de-singletonizing a shared
     * empty map.
     *
     * @return the live annotation map
     */
    @NotNull
    protected ReadOnlyKekropAnnotationMap getAnnotationMapInternal() {
        return annotationMap;
    }
}

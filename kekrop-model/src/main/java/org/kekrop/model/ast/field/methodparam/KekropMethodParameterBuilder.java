package org.kekrop.model.ast.field.methodparam;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.KekropFieldBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Builder class for creating {@link KekropMethodParameter} instances.
 */
public final class KekropMethodParameterBuilder
        extends KekropFieldBuilder<KekropMethodParameter, KekropMethodParameterBuilder> {

    /**
     * Constructs a new {@code KekropMethodParameterBuilder} with default settings.
     */
    public KekropMethodParameterBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropMethodParameterBuilder} with the specified name.
     *
     * @param name the parameter name
     */
    public KekropMethodParameterBuilder(@NotNull String name) {
        super(name);
    }

    /**
     * Constructs a new {@code KekropMethodParameterBuilder} with the specified name and type.
     *
     * @param name the parameter name
     * @param type the parameter type
     */
    public KekropMethodParameterBuilder(@NotNull String name, @NotNull KekropType type) {
        super(name, type);
    }

    /**
     * Constructs a new {@code KekropMethodParameterBuilder} initialized with properties
     * from the specified {@code KekropMethodParameter}.
     *
     * @param field the method parameter to copy properties from
     */
    public KekropMethodParameterBuilder(@NotNull KekropMethodParameter field) {
        super(field);
    }

    /**
     * Method parameters do not have an access level.
     *
     * @param accessLevel ignored
     * @return never returns normally
     * @throws UnsupportedOperationException always, as access level is not applicable for method parameters
     */
    @Override
    @NotNull
    public KekropMethodParameterBuilder withAccessLevel(@NotNull AccessLevel accessLevel)
            throws KekropStructureException {
        throw new UnsupportedOperationException("Method parameters do not have an access level");
    }

    /**
     * Builds and returns a {@code KekropMethodParameter} instance.
     *
     * @return the constructed method parameter
     * @throws KekropStructureException if the parameter has no name/type or violates constraints
     */
    @Override
    public @NotNull KekropMethodParameter build() throws KekropStructureException {
        validate();

        // Non-copying read: these checks only inspect the modifiers, so the public getter's
        // defensive copyOf would be throwaway allocation on every build().
        ReadOnlyKekropModifierList modifierList = getModifierListInternal();

        // A method parameter cannot be STATIC
        if (modifierList.contains(KekropModifier.STATIC)) {
            throw new KekropStructureException(
                    String.format("Method parameter %s cannot be STATIC", getName()));
        }

        // A method parameter cannot be ABSTRACT
        if (modifierList.contains(KekropModifier.ABSTRACT)) {
            throw new KekropStructureException(
                    String.format("Method parameter %s cannot be ABSTRACT", getName()));
        }

        // Exactly one defensive copy per collection: copy from the non-destructive internal
        // accessors (not the public getters, which already return a copyOf), then seal before
        // handing them to the immutable model. Mirrors KekropPlainClassBuilder.build().
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        return new KekropMethodParameter(
                Objects.requireNonNull(getType()),
                Objects.requireNonNull(getName()),
                modifiers,
                annotations);
    }
}

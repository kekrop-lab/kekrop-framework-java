package org.kekrop.model.ast.field.localvar;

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
 * Builder class for creating {@link KekropLocalVariable} instances.
 */
public final class KekropLocalVariableBuilder
        extends KekropFieldBuilder<KekropLocalVariable, KekropLocalVariableBuilder> {

    /**
     * Constructs a new {@code KekropLocalVariableBuilder} with default settings.
     */
    public KekropLocalVariableBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropLocalVariableBuilder} with the specified name.
     *
     * @param name the variable name
     */
    public KekropLocalVariableBuilder(@NotNull String name) {
        super(name);
    }

    /**
     * Constructs a new {@code KekropLocalVariableBuilder} with the specified name and type.
     *
     * @param name the variable name
     * @param type the variable type
     */
    public KekropLocalVariableBuilder(@NotNull String name, @NotNull KekropType type) {
        super(name, type);
    }

    /**
     * Constructs a new {@code KekropLocalVariableBuilder} initialized with properties
     * from the specified {@code KekropLocalVariable}.
     *
     * @param field the local variable to copy properties from
     */
    public KekropLocalVariableBuilder(@NotNull KekropLocalVariable field) {
        super(field);
    }

    /**
     * Local variables do not have an access level.
     *
     * @param accessLevel ignored
     * @return never returns normally
     * @throws UnsupportedOperationException always, as access level is not applicable for local variables
     */
    @Override
    @NotNull
    public KekropLocalVariableBuilder withAccessLevel(@NotNull AccessLevel accessLevel)
            throws KekropStructureException {
        throw new UnsupportedOperationException("Local variables do not have an access level");
    }

    /**
     * Builds and returns a {@code KekropLocalVariable} instance.
     *
     * @return the constructed local variable
     * @throws KekropStructureException if the variable has no name/type or violates constraints
     */
    @Override
    public @NotNull KekropLocalVariable build() throws KekropStructureException {
        if (getName() == null) {
            throw new KekropStructureException("Local variable must have a name");
        }
        if (getType() == null) {
            throw new KekropStructureException("Local variable must have a type");
        }

        ReadOnlyKekropModifierList modifierList = getModifierList();

        // A local variable cannot be STATIC
        if (modifierList.contains(KekropModifier.STATIC)) {
            throw new KekropStructureException(
                    String.format("Local variable %s cannot be STATIC", getName()));
        }

        // A local variable cannot be ABSTRACT
        if (modifierList.contains(KekropModifier.ABSTRACT)) {
            throw new KekropStructureException(
                    String.format("Local variable %s cannot be ABSTRACT", getName()));
        }

        // Defensive copies isolate the built model from later builder mutations,
        // preserving the post-instantiation immutability contract (AGENTS.md Part 2 §2).
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        return new KekropLocalVariable(getType(), getName(), modifiers, annotations);
    }
}

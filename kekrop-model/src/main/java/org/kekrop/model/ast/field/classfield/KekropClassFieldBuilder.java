package org.kekrop.model.ast.field.classfield;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.field.KekropFieldBuilder;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Builder class for creating {@link KekropClassField} instances.
 */
public final class KekropClassFieldBuilder
        extends KekropFieldBuilder<KekropClassField, KekropClassFieldBuilder> {

    /**
     * The initial value of the field (defaults to NULL).
     */
    private KekropExpression initialValue;

    /**
     * Constructs a new {@code KekropClassFieldBuilder} with default settings.
     */
    public KekropClassFieldBuilder() {
        super();
        this.initialValue = new NullExpressionBuilder().build();
    }

    /**
     * Constructs a new {@code KekropClassFieldBuilder} with the specified name.
     *
     * @param name the field name
     */
    public KekropClassFieldBuilder(@NotNull String name) {
        super(name);
        this.initialValue = new NullExpressionBuilder().build();
    }

    /**
     * Constructs a new {@code KekropClassFieldBuilder} with the specified name and type.
     *
     * @param name the field name
     * @param type the field type
     */
    public KekropClassFieldBuilder(@NotNull String name, @NotNull KekropType type) {
        super(name, type);
        this.initialValue = new NullExpressionBuilder().build();
    }

    /**
     * Constructs a new {@code KekropClassFieldBuilder} initialized with properties
     * from the specified {@code KekropClassField}.
     *
     * @param field the field to copy properties from
     */
    public KekropClassFieldBuilder(@NotNull KekropClassField field) {
        super(field);
        this.initialValue = field.getInitialValue();
    }

    /**
     * Sets the initial value of the field.
     *
     * @param initialValue the initial value expression
     * @return this builder instance
     */
    @NotNull
    public KekropClassFieldBuilder withInitialValue(@NotNull KekropExpression initialValue) {
        this.initialValue = initialValue;
        return this;
    }

    /**
     * Returns the currently set initial value.
     *
     * @return the initial value expression
     */
    @NotNull
    public KekropExpression getInitialValue() {
        return initialValue;
    }

    /**
     * Builds and returns a {@code KekropClassField} instance.
     *
     * @return the constructed class field
     * @throws KekropStructureException if the field has no name or type, or violates constraints
     */
    @Override
    public @NotNull KekropClassField build() throws KekropStructureException {
        validate();

        // Exactly one defensive copy per collection: copy from the non-destructive internal
        // accessors (not the public getters, which already return a copyOf), then seal before
        // handing them to the immutable model. Mirrors KekropPlainClassBuilder.build().
        KekropModifierList modifiers = KekropModifierList.copyOf(getModifierListInternal());
        modifiers.seal();
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        return new KekropClassField(
                Objects.requireNonNull(getType()),
                Objects.requireNonNull(getName()),
                modifiers,
                annotations,
                getInitialValue());
    }

    @Override
    protected void validate() throws KekropStructureException {
        super.validate();

        // Non-copying read: validate() only inspects the modifiers, so the public getter's
        // defensive copyOf would be throwaway allocation on every build().
        ReadOnlyKekropModifierList modifierList = getModifierListInternal();

        // A field cannot be ABSTRACT
        if (modifierList.contains(KekropModifier.ABSTRACT)) {
            throw new KekropStructureException(
                    String.format("Class field %s cannot be ABSTRACT", getName()));
        }
    }
}

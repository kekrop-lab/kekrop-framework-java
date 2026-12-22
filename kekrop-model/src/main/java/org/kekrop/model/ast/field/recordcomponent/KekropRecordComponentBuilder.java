package org.kekrop.model.ast.field.recordcomponent;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.KekropFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Builder for creating {@link KekropRecordComponent} instances.
 * <p>
 * This is the only public entry point for constructing record components, mirroring
 * {@link KekropMethodParameterBuilder}.
 * Record components are always implicitly {@code private final}, so modifier mutation methods are
 * disabled; only {@code withType}, {@code withName}, and {@code withAnnotation} are meaningful.
 */
public final class KekropRecordComponentBuilder
        extends KekropFieldBuilder<KekropRecordComponent, KekropRecordComponentBuilder> {

    /**
     * Constructs a new {@code KekropRecordComponentBuilder} with default settings.
     */
    public KekropRecordComponentBuilder() {
        super();
    }

    /**
     * Constructs a new {@code KekropRecordComponentBuilder} with the specified name.
     *
     * @param name the component name
     */
    public KekropRecordComponentBuilder(@NotNull String name) {
        super(name);
    }

    /**
     * Constructs a new {@code KekropRecordComponentBuilder} with the specified name and type.
     *
     * @param name the component name
     * @param type the component type
     */
    public KekropRecordComponentBuilder(@NotNull String name, @NotNull KekropType type) {
        super(name, type);
    }

    /**
     * Record components have an implicit, fixed modifier set ({@code private final}).
     *
     * @param accessLevel ignored
     * @return never returns normally
     * @throws UnsupportedOperationException always, as record components have a fixed access level
     */
    @Override
    @NotNull
    public KekropRecordComponentBuilder withAccessLevel(@NotNull AccessLevel accessLevel)
            throws KekropStructureException {
        throw new UnsupportedOperationException(
                "Record components are always private final; access level cannot be changed");
    }

    /**
     * Record components have an implicit, fixed modifier set ({@code private final}).
     *
     * @param modifier ignored
     * @return never returns normally
     * @throws UnsupportedOperationException always, as record component modifiers are fixed
     */
    @Override
    @NotNull
    public KekropRecordComponentBuilder withModifier(@NotNull KekropModifier modifier)
            throws KekropDuplicateException, KekropStructureException {
        throw new UnsupportedOperationException(
                "Record components are always private final; modifiers cannot be changed");
    }

    /**
     * Record components have an implicit, fixed modifier set ({@code private final}).
     *
     * @param modifierList ignored
     * @return never returns normally
     * @throws UnsupportedOperationException always, as record component modifiers are fixed
     */
    @Override
    @NotNull
    public KekropRecordComponentBuilder withModifiers(
            @NotNull ReadOnlyKekropModifierList modifierList)
            throws KekropDuplicateException, KekropStructureException {
        throw new UnsupportedOperationException(
                "Record components are always private final; modifiers cannot be changed");
    }

    /**
     * Builds and returns a {@code KekropRecordComponent} instance. The annotation map is defensively
     * copied and sealed before being handed to the immutable model.
     *
     * @return the constructed record component
     * @throws KekropStructureException if the component has no name/type or violates constraints
     */
    @Override
    @NotNull
    public KekropRecordComponent build() throws KekropStructureException {
        validate();

        // Exactly one defensive copy of the annotation map, sealed before handing it to the
        // immutable model. The modifier set is fixed (private final) and applied by the model
        // constructor itself, so it is not taken from the builder.
        KekropAnnotationMap annotations = KekropAnnotationMap.copyOf(getAnnotationMapInternal());
        annotations.seal();
        return new KekropRecordComponent(
                Objects.requireNonNull(getType()), Objects.requireNonNull(getName()), annotations);
    }
}

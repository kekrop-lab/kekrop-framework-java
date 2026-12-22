package org.kekrop.model.ast.type.array;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents an array (collection) type.
 * This class models a type that is inherently a collection of another type.
 */
public final class KekropArrayType extends KekropType {

    /**
     * The type of the elements in the collection.
     */
    @NotNull private final KekropType type;

    /**
     * Constructs a new {@code KekropArrayType} for the specified element type with annotations.
     *
     * @param type        the type of elements in the collection
     * @param annotations the annotations applied to this array dimension
     */
    KekropArrayType(@NotNull KekropType type, @NotNull ReadOnlyKekropAnnotationMap annotations) {
        super(type.getName() + "[]", annotations);
        this.type = type;
    }

    /**
     * Returns the type of elements in the collection.
     *
     * @return the element type
     */
    @NotNull
    public KekropType getType() {
        return type;
    }

    /**
     * Two array types are equal only when their element types are equal — <em>including</em> the
     * element's generic arguments. The inherited name-based identity ({@code component.getName() + "[]"})
     * erases those arguments, so it would conflate {@code List<String>[]} with {@code List<Integer>[]}
     * (and with the raw {@code List[]}); comparing the element {@code type} deeply prevents that, exactly
     * as {@link org.kekrop.model.ast.type.complex.KekropComplexType} compares its {@code argumentList}.
     */
    @Override
    public boolean equals(Object o) {
        if (!super.equals(o)) {
            return false;
        }
        KekropArrayType that = (KekropArrayType) o;
        return Objects.equals(type, that.type);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), type);
    }
}

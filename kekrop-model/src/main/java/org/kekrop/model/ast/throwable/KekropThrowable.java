package org.kekrop.model.ast.throwable;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Represents a thrown exception as a combination of a {@link KekropComplexType}
 * and its associated annotations.
 * <p>
 * This class is immutable: both the exception type and its annotation map are provided
 * at construction time and cannot be changed afterward.
 */
public final class KekropThrowable {

    /**
     * The underlying exception type represented by this instance.
     */
    @NotNull private final KekropComplexType type;

    /**
     * The annotations associated with the exception type represented by this instance.
     */
    @NotNull private final KekropAnnotationMap annotations;

    /**
     * Constructs a new {@code KekropThrowable} with the specified type and annotations.
     *
     * @param type        the underlying exception type
     * @param annotations the annotations associated with the exception type
     */
    KekropThrowable(@NotNull KekropComplexType type, @NotNull KekropAnnotationMap annotations) {
        this.type = type;
        this.annotations = annotations;
    }

    /**
     * Returns the underlying exception type.
     *
     * @return the exception type
     */
    @NotNull
    public KekropComplexType getType() {
        return type;
    }

    /**
     * Returns a read-only view of the annotations associated with the exception type.
     *
     * @return the annotation map
     */
    @NotNull
    public ReadOnlyKekropAnnotationMap getAnnotationMap() {
        return annotations;
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        KekropThrowable that = (KekropThrowable) o;
        return Objects.equals(getType(), that.getType());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(getType());
    }
}

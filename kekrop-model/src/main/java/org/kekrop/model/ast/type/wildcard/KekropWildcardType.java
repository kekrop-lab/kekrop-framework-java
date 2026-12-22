package org.kekrop.model.ast.type.wildcard;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.typearg.KekropTypeArgument;

/**
 * Represents a wildcard generic type ({@code ?}) in the Kekrop type system.
 * Supports both {@code ? extends T} and {@code ? super T}.
 */
public final class KekropWildcardType extends KekropType {

    @NotNull private final BoundType boundType;
    @Nullable private final KekropTypeArgument bound;

    public enum BoundType {
        EXTENDS("extends"),
        SUPER("super"),
        UNBOUNDED("");

        private final String name;

        BoundType(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    /**
     * Constructs a {@code KekropWildcardType}.
     */
    KekropWildcardType(
            @NotNull BoundType boundType,
            @Nullable KekropTypeArgument bound,
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        super("?", annotationMap);
        this.boundType = Objects.requireNonNull(boundType);
        this.bound = bound;
        if (boundType != BoundType.UNBOUNDED && bound == null) {
            throw new KekropStructureException("Bounded wildcard must have a bound");
        }
        if (boundType == BoundType.UNBOUNDED && bound != null) {
            throw new KekropStructureException("Unbounded wildcard must not have a bound");
        }
    }

    @NotNull
    public BoundType getBoundType() {
        return boundType;
    }

    @NotNull
    public KekropTypeArgument getBound() {
        if (bound == null) {
            throw new KekropStructureException("Unbounded wildcard has no bound");
        }
        return bound;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        KekropWildcardType that = (KekropWildcardType) o;
        return boundType == that.boundType && Objects.equals(bound, that.bound);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), boundType, bound);
    }
}

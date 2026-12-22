package org.kekrop.model.ast.type.wildcard;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.typearg.KekropTypeArgument;

/**
 * Builder for {@link KekropWildcardType}.
 */
public final class KekropWildcardTypeBuilder {
    /**
     * Constructs a new {@code KekropWildcardTypeBuilder}.
     */
    public KekropWildcardTypeBuilder() {}

    private KekropWildcardType.BoundType boundType = KekropWildcardType.BoundType.UNBOUNDED;
    private KekropTypeArgument bound;
    private ReadOnlyKekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    @NotNull
    public KekropWildcardTypeBuilder withBoundType(
            @NotNull KekropWildcardType.BoundType boundType) {
        this.boundType = boundType;
        return this;
    }

    @NotNull
    public KekropWildcardTypeBuilder withBound(KekropTypeArgument bound) {
        this.bound = bound;
        return this;
    }

    @NotNull
    public KekropWildcardTypeBuilder withAnnotationMap(
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        this.annotationMap = annotationMap;
        return this;
    }

    @NotNull
    public KekropWildcardType build() {
        Objects.requireNonNull(boundType, "Bound type must not be null");
        return new KekropWildcardType(boundType, bound, annotationMap);
    }
}

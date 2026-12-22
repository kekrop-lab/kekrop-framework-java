package org.kekrop.model.ast.type.simple;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;

/**
 * Builder for {@link KekropSimpleType}.
 */
public final class KekropSimpleTypeBuilder {
    /**
     * Constructs a new {@code KekropSimpleTypeBuilder}.
     */
    public KekropSimpleTypeBuilder() {}

    private KekropSimpleType.SimpleTypeEnum type;
    private ReadOnlyKekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    @NotNull
    public KekropSimpleTypeBuilder withType(@NotNull KekropSimpleType.SimpleTypeEnum type) {
        this.type = type;
        return this;
    }

    @NotNull
    public KekropSimpleTypeBuilder withAnnotationMap(
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        this.annotationMap = annotationMap;
        return this;
    }

    @NotNull
    public KekropSimpleType build() {
        Objects.requireNonNull(type, "Type must not be null");
        return new KekropSimpleType(type, annotationMap);
    }
}

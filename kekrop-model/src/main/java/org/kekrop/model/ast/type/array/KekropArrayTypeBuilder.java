package org.kekrop.model.ast.type.array;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.type.KekropType;

/**
 * Builder for {@link KekropArrayType}.
 */
public final class KekropArrayTypeBuilder {
    /**
     * Constructs a new {@code KekropArrayTypeBuilder}.
     */
    public KekropArrayTypeBuilder() {}

    private KekropType type;
    private ReadOnlyKekropAnnotationMap annotations = KekropAnnotationMap.empty();

    public KekropArrayTypeBuilder withType(@NotNull KekropType type) {
        this.type = type;
        return this;
    }

    public KekropArrayTypeBuilder withAnnotations(
            @NotNull ReadOnlyKekropAnnotationMap annotations) {
        this.annotations = annotations;
        return this;
    }

    @NotNull
    public KekropArrayType build() {
        Objects.requireNonNull(type, "Type must not be null");
        return new KekropArrayType(type, annotations);
    }
}

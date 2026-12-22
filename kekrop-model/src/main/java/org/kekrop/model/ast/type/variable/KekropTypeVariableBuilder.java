package org.kekrop.model.ast.type.variable;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * Builder for {@link KekropTypeVariable}.
 */
public final class KekropTypeVariableBuilder {
    /**
     * Constructs a new {@code KekropTypeVariableBuilder}.
     */
    public KekropTypeVariableBuilder() {}

    private KekropTypeParameter parameter;
    private ReadOnlyKekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    @NotNull
    public KekropTypeVariableBuilder withParameter(@NotNull KekropTypeParameter parameter) {
        this.parameter = parameter;
        return this;
    }

    @NotNull
    public KekropTypeVariableBuilder withAnnotationMap(
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        this.annotationMap = annotationMap;
        return this;
    }

    @NotNull
    public KekropTypeVariable build() {
        Objects.requireNonNull(parameter, "Type parameter must not be null");
        return new KekropTypeVariable(parameter, annotationMap);
    }
}

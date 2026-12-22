package org.kekrop.model.ast.typearg;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.KekropType;

/**
 * Builder class for creating {@link KekropTypeArgument} instances.
 */
public final class KekropTypeArgumentBuilder {

    private KekropType type;
    private KekropAnnotationMap annotations = KekropAnnotationMap.empty();

    public KekropTypeArgumentBuilder() {}

    public KekropTypeArgumentBuilder(@NotNull KekropType type) {
        this.type = type;
    }

    @NotNull
    public KekropTypeArgumentBuilder withType(@NotNull KekropType type) {
        this.type = type;
        return this;
    }

    @NotNull
    public KekropTypeArgumentBuilder withAnnotation(@NotNull KekropAnnotation annotation)
            throws KekropDuplicateException {
        if (this.annotations.isReadOnly()) {
            this.annotations = KekropAnnotationMap.copyOf(this.annotations);
        }
        this.annotations.put(annotation);
        return this;
    }

    @NotNull
    public KekropTypeArgument build() {
        if (type == null) {
            throw new KekropStructureException("Type must be set in KekropTypeArgumentBuilder");
        }
        // The constructor takes the defensive copy and seals it internally.
        return new KekropTypeArgument(type, annotations);
    }
}

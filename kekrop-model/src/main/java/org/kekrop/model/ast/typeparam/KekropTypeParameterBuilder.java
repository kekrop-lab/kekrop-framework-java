package org.kekrop.model.ast.typeparam;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * Builder class for creating {@link KekropTypeParameter} instances (declarations).
 */
public final class KekropTypeParameterBuilder {

    private String name;
    private KekropTypeArgumentList bounds = KekropTypeArgumentList.empty();
    private KekropAnnotationMap annotations = KekropAnnotationMap.empty();

    public KekropTypeParameterBuilder() {}

    public KekropTypeParameterBuilder(@NotNull String name) {
        this.name = name;
    }

    @NotNull
    public KekropTypeParameterBuilder withName(@NotNull String name) {
        this.name = name;
        return this;
    }

    @NotNull
    public KekropTypeParameterBuilder withBound(@NotNull KekropTypeArgument bound) {
        if (this.bounds.isReadOnly()) {
            this.bounds = KekropTypeArgumentList.copyOf(this.bounds);
        }
        this.bounds.add(bound);
        return this;
    }

    @NotNull
    public KekropTypeParameterBuilder withAnnotation(@NotNull KekropAnnotation annotation)
            throws KekropDuplicateException {
        if (this.annotations.isReadOnly()) {
            this.annotations = KekropAnnotationMap.copyOf(this.annotations);
        }
        this.annotations.put(annotation);
        return this;
    }

    @NotNull
    public KekropTypeParameter build() {
        if (!KekropIdentifierUtils.isValidIdentifier(name)) {
            throw new KekropStructureException("Invalid type parameter name per JLS §3.8: " + name);
        }
        // bounds are stored directly by KekropTypeParameter, so seal here; the annotation map is
        // sealed by the KekropType superconstructor.
        KekropTypeArgumentList sealedBounds = KekropTypeArgumentList.copyOf(bounds);
        sealedBounds.seal();
        return new KekropTypeParameter(name, sealedBounds, KekropAnnotationMap.copyOf(annotations));
    }
}

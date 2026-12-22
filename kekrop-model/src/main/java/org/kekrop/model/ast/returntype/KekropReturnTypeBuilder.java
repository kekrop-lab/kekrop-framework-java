package org.kekrop.model.ast.returntype;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.type.KekropType;

/**
 * Builder class for creating {@link KekropReturnType} instances.
 * Provides a fluent interface for setting the return type and its annotations.
 */
public final class KekropReturnTypeBuilder {

    /**
     * The underlying return type represented by this instance.
     */
    private KekropType type;

    /**
     * The annotations associated with the return type represented by this instance.
     */
    private final KekropAnnotationMap annotations;

    /**
     * Constructs a new {@code KekropReturnTypeBuilder} with empty annotations.
     */
    public KekropReturnTypeBuilder() {
        this.annotations = KekropAnnotationMap.of();
    }

    /**
     * Constructs a new {@code KekropReturnTypeBuilder} with the specified return type.
     *
     * @param type the return type to associate with this instance
     */
    public KekropReturnTypeBuilder(@NotNull KekropType type) {
        this();
        this.type = type;
    }

    /**
     * Sets the return type being built.
     *
     * @param type the return type to set
     * @return this builder instance
     */
    @NotNull
    public KekropReturnTypeBuilder withType(@NotNull KekropType type) {
        this.type = type;
        return this;
    }

    /**
     * Adds an annotation to the return type being built.
     *
     * @param annotation the annotation to add
     * @return this builder instance
     * @throws KekropDuplicateException if an annotation of the same type is already present
     */
    @NotNull
    public KekropReturnTypeBuilder withAnnotation(@NotNull KekropAnnotation annotation)
            throws KekropDuplicateException {
        this.annotations.put(annotation);
        return this;
    }

    /**
     * Builds a new {@code kekropReturnType} based on the current state of the builder.
     *
     * @return a new, immutable {@code kekropReturnType}
     */
    @NotNull
    public KekropReturnType build() {
        KekropAnnotationMap sealedAnnotations = KekropAnnotationMap.copyOf(annotations);
        sealedAnnotations.seal();
        return new KekropReturnType(type, sealedAnnotations);
    }
}

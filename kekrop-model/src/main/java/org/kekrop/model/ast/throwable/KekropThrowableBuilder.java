package org.kekrop.model.ast.throwable;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Builder class for creating {@link KekropThrowable} instances.
 * Provides a fluent interface for setting the exception type and its annotations.
 */
public final class KekropThrowableBuilder {

    /**
     * The underlying exception type represented by this instance.
     */
    private KekropComplexType type;

    /**
     * The annotations associated with the exception type represented by this instance.
     */
    private final KekropAnnotationMap annotations;

    /**
     * Constructs a new {@code KekropThrowableBuilder} with empty annotations.
     */
    public KekropThrowableBuilder() {
        this.annotations = KekropAnnotationMap.of();
    }

    /**
     * Constructs a new {@code KekropThrowableBuilder} with the specified exception type.
     *
     * @param type the exception type to associate with this instance
     */
    public KekropThrowableBuilder(@NotNull KekropComplexType type) {
        this();
        this.type = type;
    }

    /**
     * Sets the exception type being built.
     *
     * @param type the exception type to set
     * @return this builder instance
     */
    @NotNull
    public KekropThrowableBuilder withType(@NotNull KekropComplexType type) {
        this.type = type;
        return this;
    }

    /**
     * Adds an annotation to the exception type being built.
     *
     * @param annotation the annotation to add
     * @return this builder instance
     * @throws KekropDuplicateException if an annotation of the same type is already present
     */
    @NotNull
    public KekropThrowableBuilder withAnnotation(@NotNull KekropAnnotation annotation)
            throws KekropDuplicateException {
        this.annotations.put(annotation);
        return this;
    }

    /**
     * Builds a new {@code KekropThrowable} based on the current state of the builder.
     *
     * @return a new, immutable {@code KekropThrowable}
     */
    @NotNull
    public KekropThrowable build() {
        KekropAnnotationMap sealedAnnotations = KekropAnnotationMap.copyOf(annotations);
        sealedAnnotations.seal();
        return new KekropThrowable(type, sealedAnnotations);
    }
}

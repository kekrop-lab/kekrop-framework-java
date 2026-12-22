package org.kekrop.model.ast.class_.enum_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.KekropExpressionList;

/**
 * A builder for {@link KekropEnumConstant}. Not thread-safe; confine to one thread. {@link #withName} is
 * the only required call.
 */
public final class KekropEnumConstantBuilder {
    /**
     * Constructs an empty builder: no name, no arguments, no body, no annotations.
     */
    public KekropEnumConstantBuilder() {}

    private String name;
    private KekropExpressionList arguments = KekropExpressionList.empty();
    private KekropClass<?> body;
    private KekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    /**
     * Sets the name of the constant. Call it before {@link #withAnnotation}: the name appears in that
     * method's duplicate-annotation message.
     *
     * @param name the constant name, never {@code null}
     * @return this builder instance
     */
    @NotNull
    public KekropEnumConstantBuilder withName(@NotNull String name) {
        this.name = name;
        return this;
    }

    /**
     * Adds a constructor argument for the constant.
     *
     * @param argument the argument expression, never {@code null}
     * @return this builder instance
     */
    @NotNull
    public KekropEnumConstantBuilder withArgument(@NotNull KekropExpression argument) {
        if (this.arguments.isReadOnly()) {
            this.arguments = KekropExpressionList.copyOf(this.arguments);
        }
        this.arguments.add(argument);
        return this;
    }

    /**
     * Sets the optional body of the constant (for constant-specific anonymous class bodies).
     *
     * @param body the body class, or {@code null} if none
     * @return this builder instance
     */
    @NotNull
    public KekropEnumConstantBuilder withBody(@Nullable KekropClass<?> body) {
        this.body = body;
        return this;
    }

    /**
     * Adds an annotation declared on the constant itself. A constant carries at most one annotation of a
     * type, as a field does.
     *
     * @param annotation the annotation to add, never {@code null}
     * @return this builder instance
     * @throws KekropDuplicateException if an annotation of the same type was already added; the message
     *                                  names the annotation type and the constant (as far as
     *                                  {@link #withName} has run)
     */
    @NotNull
    public KekropEnumConstantBuilder withAnnotation(@NotNull KekropAnnotation annotation)
            throws KekropDuplicateException {
        if (this.annotationMap.isReadOnly()) {
            this.annotationMap = KekropAnnotationMap.copyOf(this.annotationMap);
        }
        try {
            this.annotationMap.put(annotation);
        } catch (KekropDuplicateException ex) {
            throw new KekropDuplicateException(
                    String.format(
                            "duplicate annotation %s in enum constant %s",
                            annotation.getType().getName(), name),
                    ex);
        }
        return this;
    }

    /**
     * Builds a {@link KekropEnumConstant} from the current state.
     *
     * @return the constructed enum constant; its arguments and annotations are sealed copies, so later calls
     *         on this builder do not change it
     * @throws KekropStructureException if no name was set
     */
    @NotNull
    public KekropEnumConstant build() throws KekropStructureException {
        if (name == null) {
            throw new KekropStructureException("Enum constant must have a name");
        }
        // Seal the defensive copy before it reaches the immutable model: KekropEnumConstant stores
        // the
        // list as-is and publishes it via getArguments(), so an unsealed copy would let a caller
        // downcast
        // the published ReadOnly view back to its mutable type and mutate a finished constant.
        KekropExpressionList sealedArguments = KekropExpressionList.copyOf(arguments);
        sealedArguments.seal();
        // Same reasoning for the annotation map: seal the copy so the published ReadOnly view
        // cannot be
        // downcast and mutated.
        KekropAnnotationMap sealedAnnotations = KekropAnnotationMap.copyOf(annotationMap);
        sealedAnnotations.seal();
        return new KekropEnumConstant(name, sealedArguments, body, sealedAnnotations);
    }
}

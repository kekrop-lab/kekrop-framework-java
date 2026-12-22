package org.kekrop.bytecode.read;

import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.attribute.AnnotationDefaultAttribute;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethod;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethodBuilder;

/**
 * Read-side reader for a single member (element) of an annotation type: collects the element's own
 * annotations and its {@code default} value from a parsed {@code MethodModel} into a
 * {@link KekropAnnotationMethodBuilder} already primed with the element signature, then exposes the built
 * {@link KekropAnnotationMethod} via {@link #getResult(KekropClass)}.
 * <p>
 * <strong>Annotation members (BYTECODE-METHODS-4).</strong> An annotation element is a body-less,
 * parameterless, {@code throws}-free abstract method (the JLS restricts annotation elements), so this
 * reader handles only the element's name + return type (primed by the host {@code ClassModelVisitor}),
 * its own annotations, and the default value from the {@code AnnotationDefault} attribute. It carries no
 * parameters or {@code Exceptions} attribute.
 * <p>
 * <strong>The owning class is supplied at materialization.</strong> The model requires every method to
 * carry an owning {@link KekropClass}, but the class under construction is not built until after its
 * members — so the host passes a stand-in owner to {@link #getResult(KekropClass)} (the same deferral the
 * BYTECODE-METHODS-3 plain-method path uses; {@code ownClass} is not part of the round-trip oracle).
 * <p>
 * <strong>The default value reuses the BYTECODE-ANNOTATIONS-1 element rules.</strong> The
 * {@code AnnotationDefault} attribute holds a <em>single unnamed {@code AnnotationValue}</em>; it is decoded
 * into one {@link KekropAnnotationParameter} by {@code AnnotationModelVisitor#readDefaultValue}, so the
 * scalar / class-literal / enum / nested-annotation / array cases (and their BYTECODE-ANNOTATIONS-1 /
 * BYTECODE-ANNOTATIONS-7 caveats) are handled by the same code the named-parameter path uses.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the read pipeline.
 */
public final class AnnotationMethodModelVisitor {

    @NotNull private final KekropAnnotationMethodBuilder builder;

    /** Element-level annotations, read at construction and applied to the builder in {@link #getResult(KekropClass)}. */
    @NotNull private final List<AnnotationModelVisitor> elementAnnotations;

    /** Set only if the element declares a {@code default}; read at construction. */
    @Nullable private final KekropAnnotationParameter defaultValue;

    /**
     * Creates a reader for an annotation element, collecting its annotations and its {@code default} value.
     *
     * @param builder the target builder, already primed by the host with the element's name, return type
     *                and modifiers; this reader fills in the element annotations and the default value
     * @param method  the parsed annotation element whose annotations and default value are read
     */
    public AnnotationMethodModelVisitor(
            @NotNull KekropAnnotationMethodBuilder builder, @NotNull AttributedElement method) {
        this.builder = builder;
        this.elementAnnotations = AnnotationModelVisitor.readAll(method);
        this.defaultValue =
                method.findAttribute(Attributes.annotationDefault())
                        .map(AnnotationDefaultAttribute::defaultValue)
                        .map(AnnotationModelVisitor::readDefaultValue)
                        .orElse(null);
    }

    /**
     * Builds the element from the primed signature, the read annotations, the optional default value
     * and the given owner.
     *
     * @param ownClass the owning class to attach (a stand-in supplied by the host; see the class note)
     * @return the built annotation element
     */
    @NotNull
    public KekropAnnotationMethod getResult(@NotNull KekropClass<?> ownClass) {
        builder.withOwnClass(ownClass);
        for (AnnotationModelVisitor annotation : elementAnnotations) {
            builder.withAnnotation(annotation.getResult());
        }
        if (defaultValue != null) {
            builder.withDefaultValue(defaultValue);
        }
        return builder.build();
    }
}

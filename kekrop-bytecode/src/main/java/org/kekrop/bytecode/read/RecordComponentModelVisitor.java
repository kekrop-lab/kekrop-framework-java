package org.kekrop.bytecode.read;

import java.lang.classfile.AttributedElement;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponentBuilder;
import org.kekrop.model.ast.type.KekropType;

/**
 * Read-side reader for a single record component: collects the annotations of a parsed
 * {@code RecordComponentInfo} into a {@link KekropRecordComponentBuilder} already
 * primed with the component's name and (erased) type, then exposes the built
 * {@link KekropRecordComponent} via {@link #getResult()}.
 * <p>
 * Mirrors {@link FieldModelVisitor} — the same generic-signature
 * split (the erased descriptor primes the builder up front; a present {@code Signature} attribute is decoded by
 * the host, once the enclosing class's type-parameter scope is known, and applied via
 * {@link #resolveType(KekropType)} before {@link #getResult()}), mapping BYTECODE-ANNOTATIONS-1 (component declaration
 * annotations, also collected by {@code AnnotationProbe}) and the record
 * node mapping.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the read pipeline.
 */
public final class RecordComponentModelVisitor {

    @NotNull private final KekropRecordComponentBuilder builder;

    /**
     * The component's generic {@code Signature}, or {@code null} for a non-generic component. Decoded by
     * the host against the enclosing class's type-parameter scope (mirroring {@link FieldModelVisitor}),
     * since a type variable in it cannot be resolved before the whole class header has been read.
     */
    @Nullable private final String componentSignature;

    /**
     * The component's descriptor-derived (erased) type, captured at construction time — before any later
     * {@link #resolveType(KekropType)} call can overwrite {@link #builder}'s own type with the
     * generic-signature-resolved one. Lets the read side match a candidate backing field
     * against this component by descriptor, not merely by name (the "never discriminate by
     * name alone" rule — see {@link #getErasedType()}).
     */
    @NotNull private final KekropType erasedType;

    /** Component annotations, read at construction and applied to the builder in {@link #getResult()}. */
    @NotNull private final List<AnnotationModelVisitor> annotations;

    /**
     * Creates a reader for a record component, capturing its erased type before any generic override.
     *
     * @param builder            the target builder, already primed with the component's name and
     *                           (erased) type by the host; this reader fills in the annotations
     * @param componentSignature the component's generic signature, or {@code null} if not generic
     * @param component          the parsed record component whose annotations are read
     * @throws NullPointerException if {@code builder} carries no type yet
     */
    public RecordComponentModelVisitor(
            @NotNull KekropRecordComponentBuilder builder,
            @Nullable String componentSignature,
            @NotNull AttributedElement component) {
        this.builder = builder;
        this.componentSignature = componentSignature;
        this.erasedType =
                Objects.requireNonNull(
                        builder.getType(),
                        "RecordComponentModelVisitor's builder must already be primed with the component's (erased) type by the host");
        // A record component is a declaration site: its annotations are read exactly like a field's
        // (BYTECODE-ANNOTATIONS-1).
        this.annotations = AnnotationModelVisitor.readAll(component);
    }

    /**
     * The component's generic {@code Signature} attribute.
     *
     * @return the raw signature, or {@code null} when the component is not generic
     */
    @Nullable
    public String getComponentSignature() {
        return componentSignature;
    }

    /**
     * The component's declared name, as primed onto the builder by the host — mirrors
     * {@link FieldModelVisitor#getName()}.
     *
     * @return the component name, never {@code null}
     * @throws NullPointerException if the host did not prime the builder with a name
     */
    @NotNull
    public String getName() {
        return Objects.requireNonNull(
                builder.getName(),
                "RecordComponentModelVisitor's builder must already be primed with the component's name by the host");
    }

    /**
     * The component's descriptor-derived (erased) type, captured at construction time — see
     * the erased-type field for why this is captured separately from
     * {@link #resolveType}'s own generic-signature override.
     *
     * @return the erased component type, never {@code null}
     */
    @NotNull
    public KekropType getErasedType() {
        return erasedType;
    }

    /**
     * Overrides the descriptor-derived (erased) component type with the generic type the host decoded
     * from {@link #getComponentSignature()} against the enclosing class scope. Call before
     * {@link #getResult()}.
     *
     * @param type the generic component type decoded from the signature
     */
    public void resolveType(@NotNull KekropType type) {
        builder.withType(type);
    }

    /**
     * Returns the record component built from the primed signature and the read annotations.
     *
     * @return the built record component
     */
    @NotNull
    public KekropRecordComponent getResult() {
        for (AnnotationModelVisitor annotation : annotations) {
            builder.withAnnotation(annotation.getResult());
        }
        return builder.build();
    }
}

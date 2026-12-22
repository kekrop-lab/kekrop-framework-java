package org.kekrop.bytecode.read;

import java.lang.classfile.AttributedElement;
import java.lang.classfile.ClassFile;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstantBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Read-side reader for a single field: collects the annotations of a parsed {@code FieldModel} into a
 * {@link KekropClassFieldBuilder} already primed with the field signature, then exposes the built
 * {@link KekropClassField} via {@link #getResult()}.
 * <p>
 * <strong>Signature only.</strong> A field maps as name, type, modifiers and
 * annotations (BYTECODE-FIELDS-1). The host ({@code ClassModelVisitor}) decodes the {@code FieldModel}
 * into the builder it hands here: the field name verbatim, the descriptor via
 * {@code TypeMapper.fromDescriptor}, and the access flags via
 * {@code ModifierMapper.fromAccessFlags(access, AccessContext.FIELD)} — the overloaded {@code 0x0040} bit
 * decodes as {@code VOLATILE} here, not the method-level {@code BRIDGE}; BYTECODE-MODIFIERS-2). This
 * reader itself only collects the field annotations.
 * <p>
 * <strong>{@code ConstantValue} (BYTECODE-FIELDS-2).</strong> A static-final constant's
 * {@code ConstantValue} attribute is decoded by the host into the matching literal expression and primed
 * onto the builder as the field's initial value <em>before</em> this reader is constructed — the
 * int-shaped kinds ({@code Z B C S I}) are disambiguated by the field descriptor. A field with no
 * {@code ConstantValue} keeps the builder's {@code NullExpression} default; a general (non-constant)
 * initializer lives in an opaque {@code <init>}/{@code <clinit>} body and is never recovered here.
 * <p>
 * <strong>Generic type.</strong> The field's {@code Signature} attribute carries its generic type. It
 * cannot be decoded here, because a type variable in it resolves against the enclosing class's type
 * parameters, known only once the whole class header has been read. So the host primes the builder with
 * the erased descriptor type and, at build time, decodes the signature in the class scope and overrides
 * via {@link #resolveType(KekropType)} (BYTECODE-GENERICS-1).
 * <p>
 * <strong>Annotations reuse the annotation reader.</strong> The field's annotations are read by
 * {@code AnnotationModelVisitor} at construction and applied to the builder in {@link #getResult()}.
 * <p>
 * <strong>Out of scope here:</strong> type annotations.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the read pipeline.
 */
public final class FieldModelVisitor {

    @NotNull private final KekropClassFieldBuilder builder;

    /**
     * The field's generic {@code Signature} attribute, or {@code null} for a non-generic field. When
     * present the host resolves it against the enclosing class's type-parameter
     * scope and overrides the descriptor-derived type via {@link #resolveType(KekropType)} before
     * {@link #getResult()} (BYTECODE-GENERICS-1).
     */
    @Nullable private final String fieldSignature;

    /**
     * The raw access-flag bitset for this field, kept alongside the already-decoded
     * {@link ReadOnlyKekropModifierList} the host primed onto {@link #builder}. {@code ModifierMapper}
     * drops {@code ACC_ENUM} as a kind-only flag with no {@code KekropModifier} home (BYTECODE-MODIFIERS-2), so
     * an enum's read path reads it here, directly off the bits, rather than through the
     * modifier list — see {@link #isEnumConstant()} / {@link #isSynthetic()}.
     */
    private final int access;

    /**
     * The field's descriptor-derived (erased) type, captured at construction time — before any later
     * {@link #resolveType(KekropType)} call can overwrite {@link #builder}'s own type with the
     * generic-signature-resolved one. Lets a record's read side match a candidate backing
     * field against its component by descriptor, not merely by name (the "never discriminate
     * by name alone" rule, the enum {@code $VALUES} precedent — see {@link #getErasedType()}).
     */
    @NotNull private final KekropType erasedType;

    /** Field annotations, read at construction and applied to the builder in {@link #getResult()}. */
    @NotNull private final List<AnnotationModelVisitor> annotations;

    /**
     * Creates a reader for a non-generic field with no raw access flags (the {@code isEnumConstant()} /
     * {@code isSynthetic()} / {@code isStatic()} / {@code isPrivateFinal()} probes then answer {@code false}).
     *
     * @param builder the target builder, already primed with the field's name, (erased) type and
     *                modifiers by the host; this reader fills in the field annotations
     * @param field   the parsed field whose annotations are read
     * @throws NullPointerException if {@code builder} carries no type yet
     */
    public FieldModelVisitor(
            @NotNull KekropClassFieldBuilder builder, @NotNull AttributedElement field) {
        this(builder, null, 0, field);
    }

    /**
     * Creates a reader for a field, keeping its generic signature and raw access flags for the host's
     * later decisions.
     *
     * @param builder        the target builder, already primed with the field's name, (erased) type and
     *                       modifiers by the host; this reader fills in the field annotations
     * @param fieldSignature the field's generic signature, or {@code null} if the field is not generic
     * @param access         the raw access-flag bitset for this field — carried alongside the builder's
     *                       already-decoded modifier list so an enum's read path can test
     *                       {@code ACC_ENUM}/{@code ACC_SYNTHETIC} directly, since {@code ModifierMapper}
     *                       drops both as kind-only/unmodelled
     * @param field          the parsed field whose annotations are read
     * @throws NullPointerException if {@code builder} carries no type yet
     */
    public FieldModelVisitor(
            @NotNull KekropClassFieldBuilder builder,
            @Nullable String fieldSignature,
            int access,
            @NotNull AttributedElement field) {
        this.builder = builder;
        this.fieldSignature = fieldSignature;
        this.access = access;
        this.erasedType =
                Objects.requireNonNull(
                        builder.getType(),
                        "FieldModelVisitor's builder must already be primed with the field's (erased) type by the host");
        this.annotations = AnnotationModelVisitor.readAll(field);
    }

    /**
     * The field's generic {@code Signature} attribute.
     *
     * @return the raw signature, or {@code null} when the field is not generic
     */
    @Nullable
    public String getFieldSignature() {
        return fieldSignature;
    }

    /**
     * The field's declared name, as primed onto the builder by the host. {@link
     * KekropClassFieldBuilder#getName()} is itself {@code @Nullable} (a fresh, unnamed builder), but
     * every builder ever handed to this reader is constructed via the host's own
     * {@code new KekropClassFieldBuilder(name)} — the name-taking constructor — so the value is never
     * actually absent here; the invariant is made explicit rather than left as an unstated assumption.
     *
     * @return the field name, never {@code null}
     * @throws NullPointerException if the host did not prime the builder with a name
     */
    @NotNull
    public String getName() {
        return Objects.requireNonNull(
                builder.getName(),
                "FieldModelVisitor's builder must already be primed with the field's name by the host");
    }

    /**
     * Whether this field represents a real enum constant ({@code ACC_ENUM} set, JVMS §4.5) — the
     * per-field flag an enum's read path uses to tell a real constant apart from the
     * compiler-synthesized {@code $VALUES} backing array, rather than matching that array's
     * compiler-chosen name.
     *
     * @return {@code true} iff {@code ACC_ENUM} is set in the raw access flags
     */
    public boolean isEnumConstant() {
        return (access & ClassFile.ACC_ENUM) != 0;
    }

    /**
     * Whether this field is compiler-generated ({@code ACC_SYNTHETIC} set) rather than declared in
     * source — the enum backing array {@code $VALUES} is the case this exists to exclude from the
     * user-declared field set, without relying on its compiler-chosen name.
     *
     * @return {@code true} iff {@code ACC_SYNTHETIC} is set in the raw access flags
     */
    public boolean isSynthetic() {
        return (access & ClassFile.ACC_SYNTHETIC) != 0;
    }

    /**
     * Whether this field is {@code static} — a record's own read side never treats a
     * {@code static} field as a component's backing field, regardless of its name: a real backing field
     * is always an instance field.
     *
     * @return {@code true} iff {@code ACC_STATIC} is set in the raw access flags
     */
    public boolean isStatic() {
        return (access & ClassFile.ACC_STATIC) != 0;
    }

    /**
     * Whether this field is both {@code private} and {@code final} — the access shape JLS
     * §8.10.3 mandates for a record component's implicit backing field. Combined with a name and
     * {@link #getErasedType()} match, this is one of the three facts the record read requires before
     * treating a candidate instance field as a backing field rather than invalid input.
     *
     * @return {@code true} iff both {@code ACC_PRIVATE} and {@code ACC_FINAL} are set in the raw access flags
     */
    public boolean isPrivateFinal() {
        return (access & (ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL))
                == (ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
    }

    /**
     * The field's descriptor-derived (erased) type, captured at construction time — see
     * the erased-type field for why this is captured separately from
     * {@link #resolveType}'s own generic-signature override.
     *
     * @return the erased field type, never {@code null}
     */
    @NotNull
    public KekropType getErasedType() {
        return erasedType;
    }

    /**
     * Overrides the descriptor-derived (erased) field type with the generic type the host decoded from
     * {@link #getFieldSignature()} against the enclosing class scope. Call before
     * {@link #getResult()}.
     *
     * @param type the generic field type decoded from the signature
     */
    public void resolveType(@NotNull KekropType type) {
        builder.withType(type);
    }

    /**
     * Applies the field's read annotations to the given enum-constant builder (BYTECODE-ENUMS-9). An enum
     * constant is a field in the class file, so its runtime-visible and runtime-invisible annotations are
     * decoded by the same readers {@link #getResult()} uses and the two paths cannot drift apart.
     *
     * @param constantBuilder the enum-constant builder to receive the annotations, in classfile order, never
     *                        {@code null}; its name and the rest of its state are left alone
     * @throws org.kekrop.model.ast.exception.KekropDuplicateException if the field carries two annotations
     *                        of one type (the builder keeps one annotation per type, as a field does)
     */
    public void applyAnnotationsTo(@NotNull KekropEnumConstantBuilder constantBuilder) {
        for (AnnotationModelVisitor annotation : annotations) {
            constantBuilder.withAnnotation(annotation.getResult());
        }
    }

    /**
     * Returns the field built from the primed signature and the read annotations.
     *
     * @return the built class field
     */
    @NotNull
    public KekropClassField getResult() {
        for (AnnotationModelVisitor annotation : annotations) {
            builder.withAnnotation(annotation.getResult());
        }
        return builder.build();
    }
}

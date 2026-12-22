package org.kekrop.bytecode.write;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.FieldBuilder;
import java.lang.classfile.attribute.ConstantValueAttribute;
import java.lang.classfile.attribute.DeprecatedAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.modifier.ModifierMapper;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpression;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpression;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpression;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpression;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpression;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Write-side walker for a single field: emits a {@link KekropClassField} into a Class-File API
 * {@link ClassBuilder} via {@code withField(...)}, writes the field's annotations and signature. The mirror of
 * {@code FieldModelVisitor}.
 * <p>
 * <strong>signature only.</strong> Emits name, type ({@code descriptor} via
 * {@code TypeMapper.toDescriptor}), modifiers ({@code access} via {@code ModifierMapper.toAccessFlags})
 * and annotations (BYTECODE-FIELDS-1).
 * <p>
 * <strong>{@code ConstantValue} (BYTECODE-FIELDS-2).</strong> A {@code ConstantValue} attribute is written
 * <em>only</em> when the field is {@code static} <em>and</em> {@code final}
 * <em>and</em> its {@code initialValue} is a concrete literal (JVMS §4.7.2); otherwise there is none.
 * The literal is unwrapped to its constant ({@code Integer}/{@code Long}/{@code Float}/
 * {@code Double}/{@code String}; a {@code boolean} to {@code Integer} 0/1 and a {@code char} to an
 * {@code Integer}). A {@code NullExpression} (the builder default) or a general expression — e.g. a
 * computed {@code <clinit>} initializer — is <em>not</em> a constant and is skipped, never constant-folded.
 * <p>
 * <strong>Generic type.</strong> A generic field type is emitted as a field
 * {@code Signature} via {@link SignatureEmitter#fieldSignature} (and none for a non-generic
 * type). The descriptor is the erasure: a parameterized type drops its arguments and a type variable
 * erases to its first bound (BYTECODE-GENERICS-13).
 * <p>
 * <strong>Annotations reuse the annotation pair.</strong> The field's annotations are built by
 * {@link AnnotationEmitter} — the same standalone walker the class level uses.
 * <p>
 * <strong>Out of scope here:</strong> type annotations.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
public final class FieldEmitter {

    /**
     * Emits {@code field} into {@code classBuilder}: a field with the erased descriptor, the access bitset, the
     * field {@code Signature} when the type is generic (BYTECODE-GENERICS-1), the {@code ConstantValue} when the
     * field is a {@code static final} literal (BYTECODE-FIELDS-2) and the field annotations.
     *
     * @param classBuilder the class builder to emit the field into
     * @param field        the field whose signature and annotations are emitted
     */
    public void emit(@NotNull ClassBuilder classBuilder, @NotNull KekropClassField field) {
        // BYTECODE-FIELDS-1 signature: type → descriptor, modifiers → access bitset (kind-agnostic;
        // ModifierMapper
        // is context-free on write, BYTECODE-MODIFIERS-2).
        KekropType type = field.getType();
        String descriptor = DescriptorErasure.fieldDescriptor(field.getName(), type);
        // (BYTECODE-GENERICS-1): a generic field type carries its full form in the Signature
        // attribute;
        // null when the type is non-generic (the erased descriptor already suffices).
        String signature = DescriptorErasure.fieldSignature(field.getName(), type);
        int access = ModifierMapper.toAccessFlags(field.getModifierList());
        // BYTECODE-FIELDS-2: the ConstantValue, or null when the field is not a static-final
        // literal constant.
        ConstantDesc constantValue = constantValueOf(field);
        DeprecatedAttribute deprecation =
                DescriptorErasure.fieldDeprecation(field.getName(), descriptor);
        classBuilder.withField(
                field.getName(),
                ClassDesc.ofDescriptor(descriptor),
                fieldBuilder -> {
                    fieldBuilder.withFlags(access);
                    if (deprecation != null) {
                        fieldBuilder.with(deprecation);
                    }
                    if (constantValue != null) {
                        fieldBuilder.with(ConstantValueAttribute.of(constantValue));
                    }
                    if (signature != null) {
                        fieldBuilder.with(
                                SignatureAttribute.of(
                                        classBuilder.constantPool().utf8Entry(signature)));
                    }
                    emitAnnotations(fieldBuilder, field.getAnnotationMap());
                });
    }

    /**
     * Computes the {@code ConstantValue} for {@code field}, or {@code null} when the field must
     * not carry one (BYTECODE-FIELDS-2). A {@code ConstantValue} is legal only on a {@code static final} field
     * (JVMS §4.7.2) whose {@code initialValue} is a concrete supported literal; a {@code NullExpression}
     * (the builder default) or any general expression (e.g. a computed {@code <clinit>} initializer) is
     * skipped, never constant-folded. The literal is unwrapped to its constant: {@code boolean}
     * to {@code Integer} 0/1 and {@code char} to an {@code Integer}, matching how every int-shaped constant
     * is stored; {@code int}/{@code long}/{@code float}/{@code double}/{@code String} directly.
     *
     * @param field the field whose ConstantValue is computed
     * @return the constant, or {@code null} when no ConstantValue is emitted
     */
    @Nullable
    private static ConstantDesc constantValueOf(@NotNull KekropClassField field) {
        ReadOnlyKekropModifierList modifiers = field.getModifierList();
        if (!modifiers.contains(KekropModifier.STATIC)
                || !modifiers.contains(KekropModifier.FINAL)) {
            return null;
        }
        KekropExpression initialValue = field.getInitialValue();
        if (initialValue instanceof IntLiteralExpression literal) {
            return literal.getValue();
        }
        if (initialValue instanceof LongLiteralExpression literal) {
            return literal.getValue();
        }
        if (initialValue instanceof FloatLiteralExpression literal) {
            return literal.getValue();
        }
        if (initialValue instanceof DoubleLiteralExpression literal) {
            return literal.getValue();
        }
        if (initialValue instanceof StringLiteralExpression literal) {
            return literal.getValue();
        }
        if (initialValue instanceof BooleanLiteralExpression literal) {
            // A boolean ConstantValue is stored as Integer 0/1 (JVMS §4.7.2).
            return literal.getValue() ? 1 : 0;
        }
        if (initialValue instanceof CharLiteralExpression literal) {
            // A char ConstantValue is stored as an Integer.
            return (int) literal.getValue();
        }
        return null;
    }

    /**
     * Emits the field annotations onto the field builder: the runtime-visible ones and the class-retention ones
     * as their two attributes, built by the shared {@link AnnotationEmitter} (BYTECODE-ANNOTATIONS-1).
     */
    private void emitAnnotations(
            @NotNull FieldBuilder fieldBuilder, @NotNull ReadOnlyKekropAnnotationMap annotations) {
        AnnotationEmitter annotationEmitter = new AnnotationEmitter();
        RuntimeVisibleAnnotationsAttribute visible =
                annotationEmitter.visibleAttribute(annotations);
        if (visible != null) {
            fieldBuilder.with(visible);
        }
        RuntimeInvisibleAnnotationsAttribute invisible =
                annotationEmitter.invisibleAttribute(annotations);
        if (invisible != null) {
            fieldBuilder.with(invisible);
        }
    }
}

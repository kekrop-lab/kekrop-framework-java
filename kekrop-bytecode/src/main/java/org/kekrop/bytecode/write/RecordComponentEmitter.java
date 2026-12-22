package org.kekrop.bytecode.write;

import java.lang.classfile.Attribute;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.DeprecatedAttribute;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.type.KekropType;

/**
 * Write-side walker for a single record component: builds the {@code RecordComponent} entry of a
 * {@link KekropRecordComponent} for the class's {@code Record} attribute, with its declaration annotations. The
 * mirror of {@code RecordComponentModelVisitor}.
 * <p>
 * <strong>Not the backing field.</strong> A record component is TWO bytecode facts — the
 * {@code RecordComponent} entry this class builds, and a {@code private final} instance field of the
 * same name and descriptor a real record also carries (JLS §8.10.3) — the backing field is emitted
 * separately by {@code ClassEmitter#emitRecordComponents}, never by {@link #info}: they are different
 * bytecode members with different write mechanics (this one carries the component's own declaration
 * annotations; the backing field, mirroring real {@code javac} output, carries none of its own — a
 * documented simplification, since neither {@code ClassFile.verify} nor a classload/execute oracle
 * inspects field-level annotation retention).
 * <p>
 * <strong>Generic type.</strong> Emitted exactly like a field's (BYTECODE-GENERICS-1 reused): the erased
 * descriptor via {@code DescriptorErasure}, plus the component's generic {@code Signature} — via the
 * same {@link SignatureEmitter#fieldSignature} a field's type already uses — when the type is generic.
 * <p>
 * <strong>Annotations reuse the annotation pair.</strong> The component's declaration annotations are built by
 * {@link AnnotationEmitter} — the same standalone walker the class/field level already uses
 * (BYTECODE-ANNOTATIONS-1, record component declaration annotations).
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
public final class RecordComponentEmitter {

    /**
     * Builds the {@code Record} attribute entry of {@code component}: the name, the erased descriptor, the
     * component's generic {@code Signature} when its type is generic and its declaration annotations.
     *
     * @param classBuilder the class builder whose constant pool the signature is interned into
     * @param component    the record component whose signature and annotations are emitted
     * @return the record component entry
     */
    @NotNull
    public RecordComponentInfo info(
            @NotNull ClassBuilder classBuilder, @NotNull KekropRecordComponent component) {
        KekropType type = component.getType();
        String descriptor = DescriptorErasure.fieldDescriptor(component.getName(), type);
        String signature = DescriptorErasure.fieldSignature(component.getName(), type);
        List<Attribute<?>> attributes = new ArrayList<>();
        if (signature != null) {
            attributes.add(SignatureAttribute.of(classBuilder.constantPool().utf8Entry(signature)));
        }
        attributes.addAll(annotationAttributes(component.getAnnotationMap()));
        return RecordComponentInfo.of(
                component.getName(), ClassDesc.ofDescriptor(descriptor), attributes);
    }

    /**
     * Emits {@code component}'s implicit backing field — {@code private final}, the same name and
     * descriptor as the component, carrying none of the component's own declaration annotations (see
     * this class's own header) — into {@code classBuilder}. A separate member from the {@code RecordComponent}
     * entry {@link #info} builds.
     *
     * @param classBuilder the class builder to emit the backing field into
     * @param component    the record component whose backing field is emitted
     */
    public void emitBackingField(
            @NotNull ClassBuilder classBuilder, @NotNull KekropRecordComponent component) {
        KekropType type = component.getType();
        String descriptor = DescriptorErasure.fieldDescriptor(component.getName(), type);
        String signature = DescriptorErasure.fieldSignature(component.getName(), type);
        DeprecatedAttribute deprecation =
                DescriptorErasure.fieldDeprecation(component.getName(), descriptor);
        classBuilder.withField(
                component.getName(),
                ClassDesc.ofDescriptor(descriptor),
                fieldBuilder -> {
                    fieldBuilder.withFlags(ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
                    if (deprecation != null) {
                        fieldBuilder.with(deprecation);
                    }
                    if (signature != null) {
                        fieldBuilder.with(
                                SignatureAttribute.of(
                                        classBuilder.constantPool().utf8Entry(signature)));
                    }
                });
    }

    /**
     * The component's declaration annotations as their runtime-visible and class-retention attributes, built by the
     * shared {@link AnnotationEmitter} (BYTECODE-ANNOTATIONS-1).
     */
    @NotNull
    private static List<Attribute<?>> annotationAttributes(
            @NotNull ReadOnlyKekropAnnotationMap annotations) {
        AnnotationEmitter annotationEmitter = new AnnotationEmitter();
        List<Attribute<?>> attributes = new ArrayList<>();
        var visible = annotationEmitter.visibleAttribute(annotations);
        if (visible != null) {
            attributes.add(visible);
        }
        var invisible = annotationEmitter.invisibleAttribute(annotations);
        if (invisible != null) {
            attributes.add(invisible);
        }
        return attributes;
    }
}

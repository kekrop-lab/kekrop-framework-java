package org.kekrop.bytecode.write;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRef;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.annotation.parameter.map.ReadOnlyKekropAnnotationParameterMap;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Write-side builder of annotations: turns a {@link KekropAnnotation} into a Class-File API {@link Annotation}
 * and groups the annotations of one element into its {@code RuntimeVisibleAnnotations} /
 * {@code RuntimeInvisibleAnnotations} attributes (and the per-parameter variants).
 * <p>
 * <strong>Reusable by design.</strong> The mirror of {@code AnnotationModelVisitor} and likewise standalone: a
 * class, field, method, record component or module host asks for the annotation attributes of its own
 * {@link ReadOnlyKekropAnnotationMap} and adds them to its builder, so member-level annotations reuse this
 * walker without change.
 * <p>
 * <strong>Value mapping</strong> (inverse of {@code AnnotationModelVisitor};
 * BYTECODE-ANNOTATIONS-1 / BYTECODE-ANNOTATIONS-4 / BYTECODE-ANNOTATIONS-7):
 * <ul>
 *   <li>scalar primitive / {@code String} → the {@link AnnotationValue} of its Java type.</li>
 *   <li>{@code KekropEnumConstantRef} → an enum value (type descriptor and constant name).</li>
 *   <li>nested {@code KekropAnnotation} → a nested annotation value, recursing.</li>
 *   <li>a {@link KekropType} (a class literal) → a class value.</li>
 *   <li>multi-value list → an array value, recursing over elements. Per BYTECODE-ANNOTATIONS-7 a size-1
 *       list is emitted as a <em>scalar</em> (the accepted lossy case); a size-0 list MUST still be
 *       emitted as an array as it has no scalar form.</li>
 * </ul>
 * <p>
 * <strong>Out of scope here:</strong> type annotations.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
public final class AnnotationEmitter {

    /**
     * Builds the Class-File API annotation for {@code annotation}: its type and one element per parameter.
     *
     * @param annotation the annotation to build
     * @return the annotation, ready to be placed into an annotations attribute
     */
    @NotNull
    public Annotation toAnnotation(@NotNull KekropAnnotation annotation) {
        ReadOnlyKekropAnnotationParameterMap values = annotation.getValues();
        List<AnnotationElement> elements = new ArrayList<>();
        for (String name : values.keySet()) {
            // Unlike the other annotation walks, the key is load-bearing here (it is the element
            // name) and
            // KekropAnnotationParameter does not carry it, so the keySet() walk stays. get() is
            // @Nullable by
            // the Map contract only: every key handed out by keySet() has a mapping in the same
            // map.
            // The Supplier overload is deliberate: this runs per annotation parameter of every
            // emitted class,
            // so the message must not be concatenated on the path where the invariant holds.
            KekropAnnotationParameter parameter =
                    Objects.requireNonNull(
                            values.get(name),
                            () ->
                                    "annotation parameter map has a value for every key its own keySet() yields; missing: "
                                            + name);
            elements.add(AnnotationElement.of(name, toValue(parameter)));
        }
        return Annotation.of(
                ClassDesc.ofDescriptor(TypeMapper.toDescriptor(annotation.getType())), elements);
    }

    /**
     * Builds an annotation element's {@code default} value (BYTECODE-METHODS-4). The default is a single
     * <em>unnamed</em> value, so it follows the same scalar/array BYTECODE-ANNOTATIONS-7 rules as a named parameter.
     *
     * @param parameter the default value to build
     * @return the annotation value for the {@code AnnotationDefault} attribute
     */
    @NotNull
    public AnnotationValue toDefaultValue(@NotNull KekropAnnotationParameter parameter) {
        return toValue(parameter);
    }

    /**
     * The {@code RuntimeVisibleAnnotations} attribute of {@code annotations} (the runtime-visible ones, in map
     * order), or {@code null} when none is visible.
     *
     * @param annotations the annotations of one class, field, method or record component
     * @return the attribute, or {@code null} when no annotation is runtime-visible
     */
    @Nullable
    public RuntimeVisibleAnnotationsAttribute visibleAttribute(
            @NotNull ReadOnlyKekropAnnotationMap annotations) {
        List<Annotation> visible = annotationsWithVisibility(annotations, true);
        return visible.isEmpty() ? null : RuntimeVisibleAnnotationsAttribute.of(visible);
    }

    /**
     * The {@code RuntimeInvisibleAnnotations} attribute of {@code annotations} (the class-retention ones, in map
     * order), or {@code null} when none is invisible.
     *
     * @param annotations the annotations of one class, field, method or record component
     * @return the attribute, or {@code null} when no annotation is class-retention
     */
    @Nullable
    public RuntimeInvisibleAnnotationsAttribute invisibleAttribute(
            @NotNull ReadOnlyKekropAnnotationMap annotations) {
        List<Annotation> invisible = annotationsWithVisibility(annotations, false);
        return invisible.isEmpty() ? null : RuntimeInvisibleAnnotationsAttribute.of(invisible);
    }

    /**
     * The {@code RuntimeVisibleParameterAnnotations} attribute for a method with one annotation map per parameter
     * (in parameter order; the entry count equals the parameter count), or {@code null} when no parameter carries
     * a visible annotation.
     *
     * @param perParameter one annotation map per parameter, in parameter order
     * @return the attribute, or {@code null} when no parameter carries a runtime-visible annotation
     */
    @Nullable
    public RuntimeVisibleParameterAnnotationsAttribute visibleParameterAttribute(
            @NotNull List<ReadOnlyKekropAnnotationMap> perParameter) {
        List<List<Annotation>> lists = new ArrayList<>();
        boolean any = false;
        for (ReadOnlyKekropAnnotationMap annotations : perParameter) {
            List<Annotation> visible = annotationsWithVisibility(annotations, true);
            any |= !visible.isEmpty();
            lists.add(visible);
        }
        return any ? RuntimeVisibleParameterAnnotationsAttribute.of(lists) : null;
    }

    /**
     * The {@code RuntimeInvisibleParameterAnnotations} attribute for a method with one annotation map per
     * parameter, or {@code null} when no parameter carries an invisible annotation.
     *
     * @param perParameter one annotation map per parameter, in parameter order
     * @return the attribute, or {@code null} when no parameter carries a class-retention annotation
     */
    @Nullable
    public RuntimeInvisibleParameterAnnotationsAttribute invisibleParameterAttribute(
            @NotNull List<ReadOnlyKekropAnnotationMap> perParameter) {
        List<List<Annotation>> lists = new ArrayList<>();
        boolean any = false;
        for (ReadOnlyKekropAnnotationMap annotations : perParameter) {
            List<Annotation> invisible = annotationsWithVisibility(annotations, false);
            any |= !invisible.isEmpty();
            lists.add(invisible);
        }
        return any ? RuntimeInvisibleParameterAnnotationsAttribute.of(lists) : null;
    }

    /** The annotations of {@code annotations} with the given runtime visibility, in map order. */
    @NotNull
    private List<Annotation> annotationsWithVisibility(
            @NotNull ReadOnlyKekropAnnotationMap annotations, boolean visible) {
        List<Annotation> result = new ArrayList<>();
        // Values, not keys: the descriptor and visibility come from the annotation itself, so the
        // key was only a
        // lookup token. Same insertion order, one map lookup fewer, no @Nullable get() in the way.
        for (KekropAnnotation annotation : annotations.values()) {
            if (annotation.isVisible() == visible) {
                result.add(toAnnotation(annotation));
            }
        }
        return result;
    }

    /**
     * Builds one parameter's value. A size-1 value list is written as a scalar (the BYTECODE-ANNOTATIONS-7 accepted
     * loss); a size-0 or size>1 list is written as an array — the size-0 case must still produce an array, since
     * an empty array has no scalar form (BYTECODE-ANNOTATIONS-7).
     */
    @NotNull
    private AnnotationValue toValue(@NotNull KekropAnnotationParameter parameter) {
        ReadOnlyKekropList<Object> elements = parameter.getValues();
        if (elements.size() == 1) {
            return toElementValue(elements.getFirst());
        }
        List<AnnotationValue> array = new ArrayList<>();
        for (Object element : elements) {
            array.add(toElementValue(element));
        }
        return AnnotationValue.ofArray(array);
    }

    /**
     * Builds a single value. The value's concrete model type selects the value kind: an enum constant, a nested
     * annotation (recursing), a {@link KekropType} (a class literal), and any boxed primitive / {@code String} as its
     * plain constant.
     */
    @NotNull
    private AnnotationValue toElementValue(@NotNull Object value) {
        return switch (value) {
            case KekropEnumConstantRef enumConstant ->
                    AnnotationValue.ofEnum(
                            ClassDesc.ofDescriptor(
                                    TypeMapper.toDescriptor(enumConstant.getEnumType())),
                            enumConstant.getConstantName());
            case KekropAnnotation nested -> AnnotationValue.ofAnnotation(toAnnotation(nested));
            case KekropType classLiteral ->
                    AnnotationValue.ofClass(
                            ClassDesc.ofDescriptor(TypeMapper.toDescriptor(classLiteral)));
            // A boxed primitive or a String: the value kind follows its Java type.
            default -> AnnotationValue.of(value);
        };
    }
}

package org.kekrop.bytecode.read;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRef;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRefBuilder;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.collection.list.KekropGenericList;

/**
 * Read-side reader for a single annotation: walks a parsed Class-File API {@link Annotation} and
 * accumulates its elements into a {@link KekropAnnotationBuilder}, then exposes the built
 * {@link KekropAnnotation} via {@link #getResult()}.
 * <p>
 * <strong>Reusable by design.</strong> This is the one recursive annotation reader; the class, field,
 * method, parameter, record-component, annotation-element and module readers all obtain their
 * annotations through {@link #readAll(AttributedElement)} / {@link #readParameterAnnotations}.
 * <p>
 * <strong>Value mapping</strong> (BYTECODE-ANNOTATIONS-1 / BYTECODE-ANNOTATIONS-3 / BYTECODE-ANNOTATIONS-4 /
 * BYTECODE-ANNOTATIONS-7): a {@code switch} over the sealed {@link AnnotationValue}.
 * <ul>
 *   <li>a constant ({@code OfBoolean} … {@code OfString}) — a scalar boxed primitive / {@code String};</li>
 *   <li>{@code OfClass} — a class literal, a {@code KekropType} value of declared type
 *       {@code java.lang.Class};</li>
 *   <li>{@code OfEnum} — an enum constant, recorded name-based as a {@code KekropEnumConstantRef}
 *       {@code (enumType, constantName)}; never a live {@code Enum<?>} (no classloading on read);</li>
 *   <li>{@code OfAnnotation} — a nested annotation, read recursively;</li>
 *   <li>{@code OfArray} — a multi-value parameter of any component kind. Per BYTECODE-ANNOTATIONS-7 a
 *       single-element array is indistinguishable from a scalar (both: a size-1 value list) and is
 *       accepted as a documented loss; an empty array stays a size-0 list, and since the class file
 *       carries no component type for it, a sentinel value type ({@code java.lang.Object}) is assigned
 *       (BYTECODE-ANNOTATIONS-8).</li>
 * </ul>
 * <p>
 * <strong>Out of scope here:</strong> type annotations.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the read pipeline.
 */
public final class AnnotationModelVisitor {

    /** Declared parameter type of a class-literal value (a {@code Class<?>}); the value itself is the referenced type. */
    private static final String CLASS_QNAME = "java.lang.Class";

    private static final String STRING_QNAME = "java.lang.String";

    /** BYTECODE-ANNOTATIONS-8 sentinel: an empty array carries no component type in bytecode, so this stands in on read. */
    private static final String OBJECT_QNAME = "java.lang.Object";

    /** The default value is unnamed in the class file; it is routed through one slot so the element rules apply unchanged. */
    private static final String DEFAULT_SLOT = "value";

    @NotNull private final KekropAnnotationBuilder builder;

    private AnnotationModelVisitor(@NotNull KekropAnnotationBuilder builder) {
        this.builder = builder;
    }

    /**
     * Reads one annotation, primed with its type and the runtime-visibility flag.
     *
     * @param annotation the parsed annotation
     * @param visible    {@code true} for a {@code RuntimeVisible} attribute, {@code false} for {@code RuntimeInvisible}
     * @return the reader holding the accumulated annotation; call {@link #getResult()} to build it
     */
    @NotNull
    public static AnnotationModelVisitor read(@NotNull Annotation annotation, boolean visible) {
        KekropAnnotationBuilder builder =
                new KekropAnnotationBuilder(annotationType(annotation)).withVisible(visible);
        addElements(builder, annotation);
        return new AnnotationModelVisitor(builder);
    }

    /**
     * Reads every declaration annotation attached to {@code element} (a class, field, method or record
     * component): the {@code RuntimeVisibleAnnotations} first, then the {@code RuntimeInvisibleAnnotations}.
     */
    @NotNull
    static List<AnnotationModelVisitor> readAll(@NotNull AttributedElement element) {
        List<AnnotationModelVisitor> result = new ArrayList<>();
        element.findAttribute(Attributes.runtimeVisibleAnnotations())
                .map(RuntimeVisibleAnnotationsAttribute::annotations)
                .ifPresent(annotations -> annotations.forEach(a -> result.add(read(a, true))));
        element.findAttribute(Attributes.runtimeInvisibleAnnotations())
                .map(RuntimeInvisibleAnnotationsAttribute::annotations)
                .ifPresent(annotations -> annotations.forEach(a -> result.add(read(a, false))));
        return result;
    }

    /**
     * Reads the parameter annotations of a method, keyed by the parameter position the attribute carries
     * (BYTECODE-METHODS-3): visible ones first, then invisible ones.
     */
    @NotNull
    static Map<Integer, List<AnnotationModelVisitor>> readParameterAnnotations(
            @NotNull AttributedElement method) {
        Map<Integer, List<AnnotationModelVisitor>> result = new HashMap<>();
        method.findAttribute(Attributes.runtimeVisibleParameterAnnotations())
                .map(RuntimeVisibleParameterAnnotationsAttribute::parameterAnnotations)
                .ifPresent(perParameter -> collectParameters(perParameter, true, result));
        method.findAttribute(Attributes.runtimeInvisibleParameterAnnotations())
                .map(RuntimeInvisibleParameterAnnotationsAttribute::parameterAnnotations)
                .ifPresent(perParameter -> collectParameters(perParameter, false, result));
        return result;
    }

    /**
     * Reads the parameter annotations of a constructor, keyed as {@link #readParameterAnnotations}. An attribute
     * that lists fewer parameters than the descriptor has (an inner class, an enum, a capturing local class) does
     * not say which parameter a list belongs to, so it assigns none (BYTECODE-ANNOTATIONS-11).
     */
    @NotNull
    static Map<Integer, List<AnnotationModelVisitor>> readConstructorParameterAnnotations(
            @NotNull AttributedElement constructor, int parameterCount) {
        Map<Integer, List<AnnotationModelVisitor>> result = new HashMap<>();
        constructor
                .findAttribute(Attributes.runtimeVisibleParameterAnnotations())
                .map(RuntimeVisibleParameterAnnotationsAttribute::parameterAnnotations)
                .filter(perParameter -> perParameter.size() >= parameterCount)
                .ifPresent(perParameter -> collectParameters(perParameter, true, result));
        constructor
                .findAttribute(Attributes.runtimeInvisibleParameterAnnotations())
                .map(RuntimeInvisibleParameterAnnotationsAttribute::parameterAnnotations)
                .filter(perParameter -> perParameter.size() >= parameterCount)
                .ifPresent(perParameter -> collectParameters(perParameter, false, result));
        return result;
    }

    /**
     * Decodes the single unnamed value of an {@code AnnotationDefault} attribute into one
     * {@link KekropAnnotationParameter}, reusing the element rules of the named-parameter path (scalars,
     * class literals, enums, nested annotations, arrays incl. the empty-array sentinel).
     */
    @NotNull
    static KekropAnnotationParameter readDefaultValue(@NotNull AnnotationValue value) {
        // Throwaway holder: only the single parameter stored under DEFAULT_SLOT is ever read back.
        KekropAnnotationBuilder holder = new KekropAnnotationBuilder(complexType(OBJECT_QNAME));
        addElement(holder, DEFAULT_SLOT, value);
        KekropAnnotationParameter parameter = holder.build().getValues().get(DEFAULT_SLOT);
        if (parameter == null) {
            throw new BytecodeException(
                    "The annotation default value was not stored under its slot");
        }
        return parameter;
    }

    /**
     * Returns the annotation built from the read elements.
     *
     * @return the built annotation
     */
    @NotNull
    public KekropAnnotation getResult() {
        return builder.build();
    }

    private static void collectParameters(
            @NotNull List<List<Annotation>> perParameter,
            boolean visible,
            @NotNull Map<Integer, List<AnnotationModelVisitor>> sink) {
        for (int position = 0; position < perParameter.size(); position++) {
            for (Annotation annotation : perParameter.get(position)) {
                sink.computeIfAbsent(position, key -> new ArrayList<>())
                        .add(read(annotation, visible));
            }
        }
    }

    @NotNull
    private static KekropComplexType annotationType(@NotNull Annotation annotation) {
        return (KekropComplexType) TypeMapper.fromDescriptor(annotation.className().stringValue());
    }

    private static void addElements(
            @NotNull KekropAnnotationBuilder builder, @NotNull Annotation annotation) {
        for (AnnotationElement element : annotation.elements()) {
            addElement(builder, element.name().stringValue(), element.value());
        }
    }

    /** Stores one named element: an array as a multi-value list, everything else as a single value. */
    private static void addElement(
            @NotNull KekropAnnotationBuilder builder,
            @NotNull String name,
            @NotNull AnnotationValue value) {
        if (value instanceof AnnotationValue.OfArray array) {
            addArray(builder, name, array);
            return;
        }
        MappedValue mapped = mapValue(value);
        builder.withParameter(name, mapped.type, mapped.value);
    }

    private static void addArray(
            @NotNull KekropAnnotationBuilder builder,
            @NotNull String name,
            @NotNull AnnotationValue.OfArray array) {
        List<Object> elements = new ArrayList<>();
        KekropType componentType = null;
        for (AnnotationValue element : array.values()) {
            // Annotation member types cannot be arrays of arrays (JLS §9.6.1), so this is
            // unreachable
            // for well-formed bytecode; fail fast rather than silently drop the nesting.
            if (element instanceof AnnotationValue.OfArray) {
                throw new BytecodeException(
                        "Nested arrays are not a valid annotation member value");
            }
            MappedValue mapped = mapValue(element);
            componentType = mapped.type;
            elements.add(mapped.value);
        }
        // BYTECODE-ANNOTATIONS-8: an empty array has no element to infer a type from, and the class
        // file stores no
        // component type for it, so a java.lang.Object sentinel stands in. The bytecode round-trip
        // stays exact because valueType is never emitted for an empty array.
        KekropType type = componentType != null ? componentType : complexType(OBJECT_QNAME);
        builder.withParameter(name, type, KekropGenericList.copyOf(elements));
    }

    /** A mapped annotation value: its inferred declared type plus the model object stored for it. */
    private record MappedValue(@NotNull KekropType type, @NotNull Object value) {}

    /**
     * Maps a single non-array value to its model representation. A class literal's declared parameter
     * type is {@code java.lang.Class} and its stored value is the referenced {@link KekropType}; an enum
     * constant is stored name-based; a nested annotation is read recursively; every other value is a boxed
     * primitive or a {@code String}, stored under the primitive/{@code String} type its kind implies
     * (BYTECODE-ANNOTATIONS-1).
     */
    @NotNull
    private static MappedValue mapValue(@NotNull AnnotationValue value) {
        return switch (value) {
            case AnnotationValue.OfBoolean v ->
                    new MappedValue(simpleType(SimpleTypeEnum.BOOLEAN), v.booleanValue());
            case AnnotationValue.OfByte v ->
                    new MappedValue(simpleType(SimpleTypeEnum.BYTE), v.byteValue());
            case AnnotationValue.OfChar v ->
                    new MappedValue(simpleType(SimpleTypeEnum.CHAR), v.charValue());
            case AnnotationValue.OfShort v ->
                    new MappedValue(simpleType(SimpleTypeEnum.SHORT), v.shortValue());
            case AnnotationValue.OfInt v ->
                    new MappedValue(simpleType(SimpleTypeEnum.INT), v.intValue());
            case AnnotationValue.OfLong v ->
                    new MappedValue(simpleType(SimpleTypeEnum.LONG), v.longValue());
            case AnnotationValue.OfFloat v ->
                    new MappedValue(simpleType(SimpleTypeEnum.FLOAT), v.floatValue());
            case AnnotationValue.OfDouble v ->
                    new MappedValue(simpleType(SimpleTypeEnum.DOUBLE), v.doubleValue());
            case AnnotationValue.OfString v ->
                    new MappedValue(complexType(STRING_QNAME), v.stringValue());
            case AnnotationValue.OfClass v ->
                    new MappedValue(
                            complexType(CLASS_QNAME),
                            TypeMapper.fromDescriptor(v.className().stringValue()));
            case AnnotationValue.OfEnum v -> {
                KekropComplexType enumType = referenceType(v.className().stringValue());
                yield new MappedValue(
                        enumType, enumConstant(enumType, v.constantName().stringValue()));
            }
            case AnnotationValue.OfAnnotation v -> {
                Annotation nested = v.annotation();
                KekropComplexType nestedType = referenceType(nested.className().stringValue());
                KekropAnnotationBuilder nestedBuilder = new KekropAnnotationBuilder(nestedType);
                addElements(nestedBuilder, nested);
                yield new MappedValue(nestedType, nestedBuilder.build());
            }
            case AnnotationValue.OfArray ignored ->
                    throw new BytecodeException(
                            "Nested arrays are not a valid annotation member value");
        };
    }

    @NotNull
    private static KekropEnumConstantRef enumConstant(
            @NotNull KekropComplexType enumType, @NotNull String constantName) {
        return new KekropEnumConstantRefBuilder()
                .withEnumType(enumType)
                .withConstantName(constantName)
                .build();
    }

    /** Parses a reference descriptor (annotation / enum / class type), failing fast if it is not one. */
    @NotNull
    private static KekropComplexType referenceType(@NotNull String descriptor) {
        KekropType type = TypeMapper.fromDescriptor(descriptor);
        if (!(type instanceof KekropComplexType complex)) {
            throw new BytecodeException("Expected a reference type descriptor, got: " + descriptor);
        }
        return complex;
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropType simpleType(@NotNull SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }
}

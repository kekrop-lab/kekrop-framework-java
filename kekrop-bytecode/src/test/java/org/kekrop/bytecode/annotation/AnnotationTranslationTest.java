package org.kekrop.bytecode.annotation;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.read.AnnotationModelVisitor;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.AnnotationEmitter;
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
 * Specification for the standalone, reusable annotation read/write pair —
 * {@link AnnotationModelVisitor} (bytecode → model) and {@link AnnotationEmitter} (model → bytecode) —
 * and the value mapping of BYTECODE-ANNOTATIONS-1 / BYTECODE-ANNOTATIONS-4 / BYTECODE-ANNOTATIONS-7.
 * <p>
 * The three directions are isolated so a symmetric bug cannot hide behind a round-trip:
 * <ul>
 *   <li>{@link ReadFromBytecode} drives a {@link AnnotationModelVisitor} from bytecode produced by a
 *       <em>raw</em> Class-File API builder (independent of our emitter) and asserts the built model.</li>
 *   <li>{@link EmitToBytecode} feeds a hand-built model to {@link AnnotationEmitter} and renders the
 *       Class-File API {@link Annotation} it builds (independent of our reader) as a flat sequence of element
 *       kinds — the level at which the BYTECODE-ANNOTATIONS-7 scalar/array rules are observable.</li>
 *   <li>{@link RoundTrip} closes model → bytecode → model and asserts model equality, with every
 *       emitted {@code byte[]} passing {@link BytecodeAssertions} ({@code AGENTS.md} Part 2 §1).</li>
 * </ul>
 */
class AnnotationTranslationTest {

    private static final String HOST_INTERNAL_NAME = "com/example/Host";
    private static final String ANNO_DESCRIPTOR = "Lcom/example/Anno;";
    private static final String ANNO_QNAME = "com.example.Anno";

    // --- bytecode (raw Class-File API builder) → model: pins the read mapping in isolation
    // -------------------

    @Nested
    class ReadFromBytecode {

        @Test
        void marker_annotationWithNoValues_readsAsTypedEmptyAnnotation() {

            byte[] bytes = classAnnotatedWith(ANNO_DESCRIPTOR, true, elements -> {});

            KekropAnnotation result = readSingleAnnotation(bytes);

            assertThat(result.getType()).isEqualTo(type(ANNO_QNAME));
            assertThat(result.isVisible()).isTrue();
            assertThat(result.getValues().isEmpty()).isTrue();
        }

        // BYTECODE-ANNOTATIONS-2
        @Test
        void scalarPrimitivesAndString_eachInferItsComponentValueType() {

            byte[] bytes =
                    classAnnotatedWith(
                            ANNO_DESCRIPTOR,
                            true,
                            elements -> {
                                elements.add(AnnotationElement.ofInt("i", 42));
                                elements.add(AnnotationElement.ofLong("j", 9_000_000_000L));
                                elements.add(AnnotationElement.ofDouble("d", 1.5d));
                                elements.add(AnnotationElement.ofBoolean("z", true));
                                elements.add(AnnotationElement.ofChar("c", 'k'));
                                elements.add(AnnotationElement.ofString("s", "hello"));
                            });

            KekropAnnotation result = readSingleAnnotation(bytes);

            // The reader has no annotation definition to consult, so each component value type is
            // inferred from the element value's kind (BYTECODE-ANNOTATIONS-1, element-kinds row).
            assertScalar(result, "i", "int", 42);
            assertScalar(result, "j", "long", 9_000_000_000L);
            assertScalar(result, "d", "double", 1.5d);
            assertScalar(result, "z", "boolean", true);
            assertScalar(result, "c", "char", 'k');
            assertScalar(result, "s", "java.lang.String", "hello");
        }

        // BYTECODE-ANNOTATIONS-2
        @Test
        void classLiteral_arrivesAsAClassValueAndMapsToClassValuedKekropType() {

            // A class literal is carried as a class element value; the model records it as
            // a KekropType value whose declared parameter type is java.lang.Class
            // (BYTECODE-ANNOTATIONS-1).
            byte[] bytes =
                    classAnnotatedWith(
                            ANNO_DESCRIPTOR,
                            true,
                            elements ->
                                    elements.add(
                                            AnnotationElement.ofClass(
                                                    "c", ConstantDescs.CD_String)));

            KekropAnnotation result = readSingleAnnotation(bytes);

            KekropAnnotationParameter param = result.getValues().get("c");
            assertThat(param).isNotNull();
            assertThat(param.getValueType().getName()).isEqualTo("java.lang.Class");
            assertThat(param.getTypeValue().getName()).isEqualTo("java.lang.String");
        }

        // BYTECODE-ANNOTATIONS-2
        @Test
        void enumConstant_isRecordedNameBasedNeverAsLiveEnum() {

            // BYTECODE-ANNOTATIONS-4: an enum element value → (enumType, constantName) pair; no
            // classloading of user code, so the value is a KekropEnumConstantRef, not an Enum<?>.
            byte[] bytes =
                    classAnnotatedWith(
                            ANNO_DESCRIPTOR,
                            true,
                            elements ->
                                    elements.add(
                                            AnnotationElement.of(
                                                    "policy",
                                                    AnnotationValue.ofEnum(
                                                            ClassDesc.ofDescriptor(
                                                                    "Ljava/lang/annotation/RetentionPolicy;"),
                                                            "RUNTIME"))));

            KekropAnnotation result = readSingleAnnotation(bytes);

            KekropAnnotationParameter param = result.getValues().get("policy");
            assertThat(param).isNotNull();
            assertThat(param.getValueType().getName())
                    .isEqualTo("java.lang.annotation.RetentionPolicy");
            KekropEnumConstantRef constant = param.getEnumConstant();
            assertThat(constant.getEnumType().getName())
                    .isEqualTo("java.lang.annotation.RetentionPolicy");
            assertThat(constant.getConstantName()).isEqualTo("RUNTIME");
        }

        // BYTECODE-ANNOTATIONS-2
        @Test
        void nestedAnnotation_isReadRecursively() {

            byte[] bytes =
                    classAnnotatedWith(
                            ANNO_DESCRIPTOR,
                            true,
                            elements ->
                                    elements.add(
                                            AnnotationElement.ofAnnotation(
                                                    "inner",
                                                    Annotation.of(
                                                            ClassDesc.ofDescriptor(
                                                                    "Lcom/example/Inner;"),
                                                            AnnotationElement.ofInt("v", 5)))));

            KekropAnnotation result = readSingleAnnotation(bytes);

            KekropAnnotationParameter param = result.getValues().get("inner");
            assertThat(param).isNotNull();
            assertThat(param.getValueType().getName()).isEqualTo("com.example.Inner");
            KekropAnnotation nested = param.getAnnotationValue();
            assertThat(nested.getType()).isEqualTo(type("com.example.Inner"));
            assertScalar(nested, "v", "int", 5);
        }

        // BYTECODE-ANNOTATIONS-3
        @Test
        void multiElementArray_becomesAMultiValueListOfTheComponentType() {

            byte[] bytes =
                    classAnnotatedWith(
                            ANNO_DESCRIPTOR,
                            true,
                            elements ->
                                    elements.add(
                                            AnnotationElement.ofArray(
                                                    "ints",
                                                    AnnotationValue.ofInt(1),
                                                    AnnotationValue.ofInt(2),
                                                    AnnotationValue.ofInt(3))));

            KekropAnnotation result = readSingleAnnotation(bytes);

            KekropAnnotationParameter param = result.getValues().get("ints");
            assertThat(param).isNotNull();
            assertThat(param.getValueType().getName()).isEqualTo("int");
            assertThat(param.getValues()).containsExactly(1, 2, 3);
        }

        // BYTECODE-ANNOTATIONS-3
        @Test
        void primitiveArray_readsAsAMultiValueListOfThePrimitiveType() {

            // Real-world input (e.g. an int[]-valued parameter compiled by javac) is an array of
            // primitive
            // constants; the reader maps an array of any component kind to a multi-value list of
            // that
            // component type (BYTECODE-ANNOTATIONS-3).
            byte[] bytes =
                    classAnnotatedWith(
                            ANNO_DESCRIPTOR,
                            true,
                            elements ->
                                    elements.add(
                                            AnnotationElement.ofArray(
                                                    "ints",
                                                    AnnotationValue.ofInt(1),
                                                    AnnotationValue.ofInt(2),
                                                    AnnotationValue.ofInt(3))));

            KekropAnnotation result = readSingleAnnotation(bytes);

            KekropAnnotationParameter param = result.getValues().get("ints");
            assertThat(param).isNotNull();
            assertThat(param.getValueType().getName()).isEqualTo("int");
            assertThat(param.getValues()).containsExactly(1, 2, 3);
        }

        @Test
        void singleElementArray_collapsesToASizeOneList_indistinguishableFromScalar() {

            // BYTECODE-ANNOTATIONS-7 (accepted loss): a 1-element array and a scalar both land as a
            // size-1 list;
            // the array-ness is not preserved, which is byte-level only and never semantic in Java.
            byte[] bytes =
                    classAnnotatedWith(
                            ANNO_DESCRIPTOR,
                            true,
                            elements ->
                                    elements.add(
                                            AnnotationElement.ofArray(
                                                    "ints", AnnotationValue.ofInt(7))));

            KekropAnnotation result = readSingleAnnotation(bytes);

            KekropAnnotationParameter param = result.getValues().get("ints");
            assertThat(param).isNotNull();
            assertThat(param.getValueType().getName()).isEqualTo("int");
            assertThat(param.getValues()).containsExactly(7);
        }

        @Test
        void invisibleAnnotation_carriesVisibilityFromTheHostOpening() {

            byte[] bytes =
                    classAnnotatedWith(
                            ANNO_DESCRIPTOR,
                            false,
                            elements -> elements.add(AnnotationElement.ofInt("i", 1)));

            KekropAnnotation result = readSingleAnnotation(bytes);

            // visible=false ⇒ RuntimeInvisible (the @Retention level); the host primes the builder
            // with
            // the flag and the value visitor must not disturb it (BYTECODE-ANNOTATIONS-1).
            assertThat(result.isVisible()).isFalse();
        }
    }

    // --- model → bytecode (rendered Annotation): pins the emitter's exact element kinds
    // ----------------

    @Nested
    class EmitToBytecode {

        @Test
        void marker_emitsOnlyVisitEnd() {

            KekropAnnotation model = new KekropAnnotationBuilder(type(ANNO_QNAME)).build();

            assertThat(emitAndRecord(model)).containsExactly("visitEnd");
        }

        // BYTECODE-ANNOTATIONS-2
        @Test
        void scalarInt_emittedAsAPlainVisit() {

            KekropAnnotation model =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("i", prim(SimpleTypeEnum.INT), 42)
                            .build();

            assertThat(emitAndRecord(model)).containsExactly("visit:i:Integer(42)", "visitEnd");
        }

        @Test
        void string_emittedAsAPlainVisit() {

            KekropAnnotation model =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("s", type("java.lang.String"), "hello")
                            .build();

            assertThat(emitAndRecord(model)).containsExactly("visit:s:String(hello)", "visitEnd");
        }

        // BYTECODE-ANNOTATIONS-2
        @Test
        void classLiteral_emittedAsAnAsmTypeValue() {

            KekropAnnotation model =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("c", type("java.lang.Class"), type("java.lang.String"))
                            .build();

            // A java.lang.Class-typed value is written back as a class element value, not as a name
            // string.
            assertThat(emitAndRecord(model))
                    .containsExactly("visit:c:Type(Ljava/lang/String;)", "visitEnd");
        }

        // BYTECODE-ANNOTATIONS-2
        @Test
        void enumConstant_emittedViaVisitEnumWithItsDescriptor() {

            KekropAnnotation model =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter(
                                    "policy",
                                    type("java.lang.annotation.RetentionPolicy"),
                                    runtimePolicy())
                            .build();

            assertThat(emitAndRecord(model))
                    .containsExactly(
                            "visitEnum:policy:Ljava/lang/annotation/RetentionPolicy;:RUNTIME",
                            "visitEnd");
        }

        // BYTECODE-ANNOTATIONS-2
        @Test
        void nestedAnnotation_opensAChildVisitorAndClosesIt() {

            KekropAnnotation nested =
                    new KekropAnnotationBuilder(type("com.example.Inner"))
                            .withParameter("v", prim(SimpleTypeEnum.INT), 5)
                            .build();
            KekropAnnotation model =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("inner", type("com.example.Inner"), nested)
                            .build();

            // The child opened for the nested annotation MUST be closed with its own visitEnd, else
            // the
            // produced bytecode is malformed; the trailing visitEnd closes the outer annotation.
            assertThat(emitAndRecord(model))
                    .containsExactly(
                            "visitAnnotation:inner:Lcom/example/Inner;",
                            "visit:v:Integer(5)",
                            "visitEnd",
                            "visitEnd");
        }

        // BYTECODE-ANNOTATIONS-3
        @Test
        void multiElementList_emittedViaVisitArrayOverEachElement() {

            KekropAnnotation model =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter(
                                    "ints", prim(SimpleTypeEnum.INT), KekropGenericList.of(1, 2, 3))
                            .build();

            assertThat(emitAndRecord(model))
                    .containsExactly(
                            "visitArray:ints",
                            "visit:null:Integer(1)",
                            "visit:null:Integer(2)",
                            "visit:null:Integer(3)",
                            "visitEnd",
                            "visitEnd");
        }

        @Test
        void singleElementList_emittedAsAScalarNotAnArray() {

            // BYTECODE-ANNOTATIONS-7: a size-1 list has a scalar form, so it is written as a scalar
            // visit — NOT
            // via visitArray. (read(write(@Foo({x}))) therefore yields @Foo(x), the accepted loss.)
            KekropAnnotation model =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter(
                                    "ints", prim(SimpleTypeEnum.INT), KekropGenericList.of(7))
                            .build();

            assertThat(emitAndRecord(model)).containsExactly("visit:ints:Integer(7)", "visitEnd");
        }

        // BYTECODE-ANNOTATIONS-8
        @Test
        void emptyList_mustStillBeEmittedViaVisitArray() {

            // BYTECODE-ANNOTATIONS-7: a size-0 list has NO scalar form, so it must be written via
            // visitArray
            // (opened and immediately closed) — otherwise the empty array would vanish entirely.
            KekropAnnotation model =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("ints", prim(SimpleTypeEnum.INT), KekropGenericList.of())
                            .build();

            assertThat(emitAndRecord(model))
                    .containsExactly("visitArray:ints", "visitEnd", "visitEnd");
        }

        @Test
        void reusedEmitter_handlesTwoAnnotationsIndependently() {

            // Cross-cutting contract: the translator holds no state between calls, so one emitter
            // instance must produce independent output for two different annotations.
            AnnotationEmitter emitter = new AnnotationEmitter();
            KekropAnnotation first =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("i", prim(SimpleTypeEnum.INT), 1)
                            .build();
            KekropAnnotation second =
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("s", type("java.lang.String"), "x")
                            .build();

            List<String> firstCalls = AnnotationRecorder.record(emitter.toAnnotation(first));
            List<String> secondCalls = AnnotationRecorder.record(emitter.toAnnotation(second));

            assertThat(firstCalls).containsExactly("visit:i:Integer(1)", "visitEnd");
            assertThat(secondCalls).containsExactly("visit:s:String(x)", "visitEnd");
        }
    }

    // --- model → bytecode → model: the model-equality round-trip oracle --------------------------

    @Nested
    class RoundTrip {

        @Test
        void markerAnnotation_roundTripsEqual() {
            assertRoundTrips(new KekropAnnotationBuilder(type(ANNO_QNAME)).build());
        }

        @Test
        void scalarMix_roundTripsEqual() {
            assertRoundTrips(
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("i", prim(SimpleTypeEnum.INT), 42)
                            .withParameter("z", prim(SimpleTypeEnum.BOOLEAN), true)
                            .withParameter("s", type("java.lang.String"), "hello")
                            .build());
        }

        @Test
        void classLiteral_roundTripsEqual() {
            assertRoundTrips(
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("c", type("java.lang.Class"), type("java.lang.String"))
                            .build());
        }

        @Test
        void enumConstant_roundTripsEqual() {
            assertRoundTrips(
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter(
                                    "policy",
                                    type("java.lang.annotation.RetentionPolicy"),
                                    runtimePolicy())
                            .build());
        }

        @Test
        void nestedAnnotation_roundTripsEqual() {
            KekropAnnotation nested =
                    new KekropAnnotationBuilder(type("com.example.Inner"))
                            .withParameter("v", prim(SimpleTypeEnum.INT), 5)
                            .build();
            assertRoundTrips(
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("inner", type("com.example.Inner"), nested)
                            .build());
        }

        @Test
        void multiElementArray_roundTripsEqual() {
            assertRoundTrips(
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter(
                                    "ints", prim(SimpleTypeEnum.INT), KekropGenericList.of(1, 2, 3))
                            .build());
        }

        @Test
        void arrayOfEnumConstants_roundTripsEqual() {
            assertRoundTrips(
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter(
                                    "policies",
                                    type("java.lang.annotation.RetentionPolicy"),
                                    KekropGenericList.of(runtimePolicy(), sourcePolicy()))
                            .build());
        }

        @Test
        void invisibleAnnotation_preservesVisibility() {
            assertRoundTrips(
                    new KekropAnnotationBuilder(type(ANNO_QNAME))
                            .withParameter("i", prim(SimpleTypeEnum.INT), 1)
                            .withVisible(false)
                            .build());
        }
    }

    // === helpers =================================================================================

    /** Asserts {@code read(write(model))} is model-equal to {@code model} and the bytes verify clean. */
    private static void assertRoundTrips(KekropAnnotation model) {
        byte[] bytes = emitIntoClass(model);
        BytecodeAssertions.assertValid(bytes);

        KekropAnnotation result = readSingleAnnotation(bytes);

        assertThat(result).isEqualTo(model);
    }

    /** Emits the model into the single class-level annotation of a minimal host class. */
    private static byte[] emitIntoClass(KekropAnnotation model) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(HOST_INTERNAL_NAME),
                        classBuilder -> {
                            classBuilder.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            classBuilder.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            Annotation annotation = new AnnotationEmitter().toAnnotation(model);
                            // The visibility flag selects
                            // RuntimeVisible/RuntimeInvisibleAnnotations.
                            classBuilder.with(
                                    model.isVisible()
                                            ? RuntimeVisibleAnnotationsAttribute.of(annotation)
                                            : RuntimeInvisibleAnnotationsAttribute.of(annotation));
                        });
    }

    /** Feeds the model to a fresh {@link AnnotationEmitter} and renders the annotation it builds. */
    private static List<String> emitAndRecord(KekropAnnotation model) {
        return AnnotationRecorder.record(new AnnotationEmitter().toAnnotation(model));
    }

    /** Builds a host class with a single class-level annotation written by the given body. */
    private static byte[] classAnnotatedWith(
            String descriptor, boolean visible, Consumer<List<AnnotationElement>> body) {
        List<AnnotationElement> elements = new ArrayList<>();
        body.accept(elements);
        Annotation annotation = Annotation.of(ClassDesc.ofDescriptor(descriptor), elements);
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(HOST_INTERNAL_NAME),
                        cw -> {
                            cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            cw.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            cw.withSuperclass(ConstantDescs.CD_Object);
                            cw.with(
                                    visible
                                            ? RuntimeVisibleAnnotationsAttribute.of(annotation)
                                            : RuntimeInvisibleAnnotationsAttribute.of(annotation));
                        });
    }

    /**
     * Reads the single class-level annotation back, wiring it to an {@link AnnotationModelVisitor} the
     * way the {@code ClassModelVisitor} attach point will: prime a builder with the descriptor's
     * type and the {@code visible} flag, then let the value visitor accumulate into it.
     */
    private static KekropAnnotation readSingleAnnotation(byte[] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        var visible = model.findAttribute(Attributes.runtimeVisibleAnnotations());
        if (visible.isPresent()) {
            return AnnotationModelVisitor.read(visible.get().annotations().getFirst(), true)
                    .getResult();
        }
        var invisible = model.findAttribute(Attributes.runtimeInvisibleAnnotations()).orElseThrow();
        return AnnotationModelVisitor.read(invisible.annotations().getFirst(), false).getResult();
    }

    private static void assertScalar(
            KekropAnnotation annotation, String key, String expectedType, Object expectedValue) {
        KekropAnnotationParameter param = annotation.getValues().get(key);
        assertThat(param).as("parameter '%s'", key).isNotNull();
        assertThat(param.getValueType().getName()).isEqualTo(expectedType);
        assertThat(param.getValue()).isEqualTo(expectedValue);
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType prim(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropEnumConstantRef runtimePolicy() {
        return new KekropEnumConstantRefBuilder()
                .withEnumType(type("java.lang.annotation.RetentionPolicy"))
                .withConstantName("RUNTIME")
                .build();
    }

    private static KekropEnumConstantRef sourcePolicy() {
        return new KekropEnumConstantRefBuilder()
                .withEnumType(type("java.lang.annotation.RetentionPolicy"))
                .withConstantName("SOURCE")
                .build();
    }

    /**
     * Renders the Class-File API {@link Annotation} the emitter built as a flat, depth-first sequence of
     * strings: one entry per element value ({@code visit}, {@code visitEnum}), one per opened nested annotation or
     * array ({@code visitAnnotation}, {@code visitArray}), and a {@code visitEnd} closing the annotation and every
     * nested annotation or array. The element kinds are what the class file records, independent of our reader.
     */
    private static final class AnnotationRecorder {

        private final List<String> calls = new ArrayList<>();

        static List<String> record(Annotation annotation) {
            AnnotationRecorder recorder = new AnnotationRecorder();
            recorder.annotation(annotation);
            return recorder.calls;
        }

        private void annotation(Annotation annotation) {
            for (AnnotationElement element : annotation.elements()) {
                value(element.name().stringValue(), element.value());
            }
            calls.add("visitEnd");
        }

        private void value(String name, AnnotationValue value) {
            switch (value) {
                case AnnotationValue.OfEnum e ->
                        calls.add(
                                "visitEnum:"
                                        + name
                                        + ":"
                                        + e.className().stringValue()
                                        + ":"
                                        + e.constantName().stringValue());
                case AnnotationValue.OfAnnotation a -> {
                    calls.add(
                            "visitAnnotation:"
                                    + name
                                    + ":"
                                    + a.annotation().className().stringValue());
                    annotation(a.annotation());
                }
                case AnnotationValue.OfArray array -> {
                    calls.add("visitArray:" + name);
                    for (AnnotationValue element : array.values()) {
                        value(null, element);
                    }
                    calls.add("visitEnd");
                }
                case AnnotationValue.OfClass c ->
                        calls.add("visit:" + name + ":Type(" + c.className().stringValue() + ")");
                case AnnotationValue.OfInt i ->
                        calls.add("visit:" + name + ":Integer(" + i.intValue() + ")");
                case AnnotationValue.OfString s ->
                        calls.add("visit:" + name + ":String(" + s.stringValue() + ")");
                case AnnotationValue.OfBoolean b ->
                        calls.add("visit:" + name + ":Boolean(" + b.booleanValue() + ")");
                case AnnotationValue.OfByte b ->
                        calls.add("visit:" + name + ":Byte(" + b.byteValue() + ")");
                case AnnotationValue.OfChar c ->
                        calls.add("visit:" + name + ":Character(" + c.charValue() + ")");
                case AnnotationValue.OfShort s ->
                        calls.add("visit:" + name + ":Short(" + s.shortValue() + ")");
                case AnnotationValue.OfLong l ->
                        calls.add("visit:" + name + ":Long(" + l.longValue() + ")");
                case AnnotationValue.OfFloat f ->
                        calls.add("visit:" + name + ":Float(" + f.floatValue() + ")");
                case AnnotationValue.OfDouble d ->
                        calls.add("visit:" + name + ":Double(" + d.doubleValue() + ")");
            }
        }
    }
}

package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.MethodBuilder;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Specification for the annotations of a constructor read from a compiled class: a constructor's
 * {@code RuntimeVisibleAnnotations} (runtime retention) and {@code RuntimeInvisibleAnnotations} (class
 * retention) must reach the read model's {@code KekropConstructor.getAnnotationMap()} exactly as the same
 * annotations on a method reach {@code KekropPlainMethod.getAnnotationMap()}.
 * <p>
 * A canonical constructor and a compact constructor of a record are the same {@code <init>} in a class file
 * (the compact form is a source-level shorthand and leaves no marker), so one record case covers both.
 */
class ConstructorAnnotationReadTest {

    private static final ClassDesc HOST = ClassDesc.of("com.example.Host");
    private static final ClassDesc RUNTIME_ANNO = ClassDesc.of("com.example.RuntimeAnno");
    private static final ClassDesc CLASS_ANNO = ClassDesc.of("com.example.ClassAnno");
    private static final ClassDesc RECORD_PARENT = ClassDesc.of("java.lang.Record");

    private final BytecodeMapper mapper = new BytecodeMapper();

    @Nested
    class PlainClass {

        // Pins BYTECODE-ANNOTATIONS-1
        @Test
        void methodAnnotations_ofBothRetentions_areReadIntoTheModel() {

            KekropPlainClass model = (KekropPlainClass) mapper.read(plainClassBytes());

            KekropPlainMethod method = model.getDeclaredMethods().get(0);
            assertThat(method.getName()).isEqualTo("run");
            assertAnnotations(
                    method.getAnnotationMap().get(type("com.example.RuntimeAnno")),
                    method.getAnnotationMap().get(type("com.example.ClassAnno")));
        }

        // Pins BYTECODE-ANNOTATIONS-1
        @Test
        void constructorAnnotations_ofBothRetentions_areReadIntoTheModel() {

            KekropPlainClass model = (KekropPlainClass) mapper.read(plainClassBytes());

            assertThat(model.getConstructorList()).hasSize(1);
            KekropConstructor constructor = model.getConstructorList().get(0);
            assertAnnotations(
                    constructor.getAnnotationMap().get(type("com.example.RuntimeAnno")),
                    constructor.getAnnotationMap().get(type("com.example.ClassAnno")));
        }
    }

    @Nested
    class RecordClass {

        // Pins BYTECODE-ANNOTATIONS-1
        @Test
        void canonicalConstructorAnnotations_ofBothRetentions_areReadIntoTheModel() {

            KekropRecord model = (KekropRecord) mapper.read(recordBytes());

            assertThat(model.getConstructorList()).hasSize(1);
            KekropConstructor constructor = model.getConstructorList().get(0);
            assertAnnotations(
                    constructor.getAnnotationMap().get(type("com.example.RuntimeAnno")),
                    constructor.getAnnotationMap().get(type("com.example.ClassAnno")));
        }
    }

    @Nested
    class WriteBack {

        // Pins BYTECODE-ANNOTATIONS-1
        @Test
        void plainClassConstructorAnnotations_surviveWriteBackExactlyOnce() {

            byte[] original = plainClassBytes();

            byte[] rewritten =
                    mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));

            BytecodeAssertions.assertValid(rewritten);
            assertConstructorCarriesEachAnnotationOnce(rewritten);
            KekropPlainClass reread = (KekropPlainClass) mapper.read(rewritten);
            assertThat(reread.getConstructorList()).hasSize(1);
            KekropConstructor constructor = reread.getConstructorList().get(0);
            assertAnnotations(
                    constructor.getAnnotationMap().get(type("com.example.RuntimeAnno")),
                    constructor.getAnnotationMap().get(type("com.example.ClassAnno")));
        }

        // Pins BYTECODE-ANNOTATIONS-1
        @Test
        void recordConstructorAnnotations_surviveWriteBackExactlyOnce() {

            byte[] original = recordBytes();

            byte[] rewritten =
                    mapper.write(mapper.read(original), WriteOptions.ofOriginalBytes(original));

            BytecodeAssertions.assertValid(rewritten);
            assertConstructorCarriesEachAnnotationOnce(rewritten);
            KekropRecord reread = (KekropRecord) mapper.read(rewritten);
            assertThat(reread.getConstructorList()).hasSize(1);
            KekropConstructor constructor = reread.getConstructorList().get(0);
            assertAnnotations(
                    constructor.getAnnotationMap().get(type("com.example.RuntimeAnno")),
                    constructor.getAnnotationMap().get(type("com.example.ClassAnno")));
        }

        /** Exactly one {@code <init>}, with exactly one annotation of each retention, each {@code value = "x"}. */
        private void assertConstructorCarriesEachAnnotationOnce(byte[] bytes) {
            List<MethodModel> constructors =
                    ClassFile.of().parse(bytes).methods().stream()
                            .filter(method -> method.methodName().equalsString("<init>"))
                            .toList();
            assertThat(constructors).hasSize(1);
            MethodModel constructor = constructors.getFirst();
            List<RuntimeVisibleAnnotationsAttribute> visible =
                    constructor.attributes().stream()
                            .filter(RuntimeVisibleAnnotationsAttribute.class::isInstance)
                            .map(RuntimeVisibleAnnotationsAttribute.class::cast)
                            .toList();
            List<RuntimeInvisibleAnnotationsAttribute> invisible =
                    constructor.attributes().stream()
                            .filter(RuntimeInvisibleAnnotationsAttribute.class::isInstance)
                            .map(RuntimeInvisibleAnnotationsAttribute.class::cast)
                            .toList();
            assertThat(visible).hasSize(1);
            assertThat(invisible).hasSize(1);
            assertThat(visible.getFirst().annotations()).hasSize(1);
            assertThat(invisible.getFirst().annotations()).hasSize(1);
            assertThat(visible.getFirst().annotations().getFirst().classSymbol())
                    .isEqualTo(RUNTIME_ANNO);
            assertThat(invisible.getFirst().annotations().getFirst().classSymbol())
                    .isEqualTo(CLASS_ANNO);
            assertThat(visible.getFirst().annotations().getFirst().elements()).hasSize(1);
            assertThat(invisible.getFirst().annotations().getFirst().elements()).hasSize(1);
        }
    }

    /** Both annotations present, with the right visibility and the {@code value = "x"} element. */
    private static void assertAnnotations(
            KekropAnnotation runtime, KekropAnnotation classRetention) {
        assertThat(runtime).as("the runtime-retention annotation").isNotNull();
        assertThat(runtime.isVisible()).isTrue();
        assertThat(valueOf(runtime)).isEqualTo("x");
        assertThat(classRetention).as("the class-retention annotation").isNotNull();
        assertThat(classRetention.isVisible()).isFalse();
        assertThat(valueOf(classRetention)).isEqualTo("x");
    }

    /** The {@code value} element's value; fails with a clear message when the element is absent. */
    private static Object valueOf(KekropAnnotation annotation) {
        KekropAnnotationParameter parameter = annotation.getValues().get("value");
        assertThat(parameter).as("the annotation's value element").isNotNull();
        return parameter.getValue();
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    /** Attaches one runtime-retention and one class-retention annotation, each with {@code value = "x"}. */
    private static void annotate(MethodBuilder method) {
        method.with(
                RuntimeVisibleAnnotationsAttribute.of(
                        Annotation.of(RUNTIME_ANNO, AnnotationElement.ofString("value", "x"))));
        method.with(
                RuntimeInvisibleAnnotationsAttribute.of(
                        Annotation.of(CLASS_ANNO, AnnotationElement.ofString("value", "x"))));
    }

    /** A public class with an annotated public no-argument constructor and an annotated method. */
    private static byte[] plainClassBytes() {
        return ClassFile.of()
                .build(
                        HOST,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            clb.withMethod(
                                    "<init>",
                                    ConstantDescs.MTD_void,
                                    ClassFile.ACC_PUBLIC,
                                    mb -> {
                                        annotate(mb);
                                        mb.withCode(cob ->
                                                cob.aload(0)
                                                        .invokespecial(
                                                                ConstantDescs.CD_Object,
                                                                "<init>",
                                                                ConstantDescs.MTD_void)
                                                        .return_());
                                    });
                            clb.withMethod(
                                    "run",
                                    ConstantDescs.MTD_void,
                                    ClassFile.ACC_PUBLIC,
                                    mb -> {
                                        annotate(mb);
                                        mb.withCode(CodeBuilder::return_);
                                    });
                        });
    }

    /** A record {@code Host(int x)} whose canonical constructor is annotated. */
    private static byte[] recordBytes() {
        return ClassFile.of()
                .build(
                        HOST,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_FINAL
                                            | ClassFile.ACC_SUPER);
                            clb.withSuperclass(RECORD_PARENT);
                            clb.withField(
                                    "x",
                                    ConstantDescs.CD_int,
                                    ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
                            clb.withMethod(
                                    "<init>",
                                    MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_int),
                                    ClassFile.ACC_PUBLIC,
                                    mb -> {
                                        annotate(mb);
                                        mb.withCode(cob ->
                                                cob.aload(0)
                                                        .invokespecial(
                                                                RECORD_PARENT,
                                                                "<init>",
                                                                ConstantDescs.MTD_void)
                                                        .aload(0)
                                                        .iload(1)
                                                        .putfield(HOST, "x", ConstantDescs.CD_int)
                                                        .return_());
                                    });
                            clb.withMethod(
                                    "x",
                                    MethodTypeDesc.of(ConstantDescs.CD_int),
                                    ClassFile.ACC_PUBLIC,
                                    mb ->
                                            mb.withCode(cob ->
                                                    cob.aload(0)
                                                            .getfield(
                                                                    HOST, "x", ConstantDescs.CD_int)
                                                            .ireturn()));
                            clb.with(
                                    RecordAttribute.of(
                                            List.of(
                                                    RecordComponentInfo.of(
                                                            "x", ConstantDescs.CD_int))));
                        });
    }
}

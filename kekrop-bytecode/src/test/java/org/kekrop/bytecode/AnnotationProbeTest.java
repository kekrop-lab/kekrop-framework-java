package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.Annotation;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.TypeAnnotation;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleTypeAnnotationsAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A specification for {@link AnnotationProbe#annotationNames(byte[])}:
 * the cheap model-free pass MUST collect the fully qualified names of every annotation reachable at
 * class / field / method / parameter / record-component level — for BOTH {@code RuntimeVisible} and
 * {@code RuntimeInvisible} — and MUST NOT collect JSR-308 type-use annotations.
 * <p>
 * Fixtures are raw {@code .class} bytes built directly with the Class-File API so each
 * annotation location is exercised by the exact attribute the contract names ({@code RuntimeVisibleAnnotations}
 * and {@code RuntimeInvisibleAnnotations} on the class, field, method and record component, and the parameter
 * annotation attributes on the method), with a type-use annotation deliberately surfaced only through
 * {@code RuntimeVisibleTypeAnnotations} to pin the exclusion. The oracle is the returned {@code Set<String>}
 * itself — no full model is built.
 */
class AnnotationProbeTest {

    private static final String CLASS_ANNO = "com.example.anno.ClassAnno";
    private static final String FIELD_ANNO = "com.example.anno.FieldAnno";
    private static final String METHOD_ANNO = "com.example.anno.MethodAnno";
    private static final String PARAM_ANNO = "com.example.anno.ParamAnno";
    private static final String TYPE_USE_ANNO = "com.example.anno.TypeUse";
    private static final String RECORD_COMPONENT_ANNO = "com.example.anno.RecordComponentAnno";

    private final AnnotationProbe probe = new AnnotationProbe();

    // BYTECODE-PROBES-1
    @Test
    void collectsAnnotationsFromEveryLevel_visibleAndInvisible() {

        // class-level (visible), field-level (INVISIBLE), method-level (visible), parameter-level
        // (visible)
        byte[] classBytes =
                classWith(cw -> {
                    cw.with(RuntimeVisibleAnnotationsAttribute.of(annotation(CLASS_ANNO)));

                    cw.withField(
                            "f",
                            ConstantDescs.CD_int,
                            fb -> {
                                fb.withFlags(ClassFile.ACC_PRIVATE);
                                fb.with(
                                        RuntimeInvisibleAnnotationsAttribute.of(
                                                annotation(FIELD_ANNO)));
                            });

                    cw.withMethod(
                            "m",
                            MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_int),
                            ClassFile.ACC_PUBLIC,
                            mb -> {
                                mb.with(
                                        RuntimeVisibleAnnotationsAttribute.of(
                                                annotation(METHOD_ANNO)));
                                mb.with(
                                        RuntimeVisibleParameterAnnotationsAttribute.of(
                                                List.of(List.of(annotation(PARAM_ANNO)))));
                                mb.withCode(CodeBuilder::return_);
                            });
                });

        assertThat(probe.annotationNames(classBytes))
                .containsExactlyInAnyOrder(CLASS_ANNO, FIELD_ANNO, METHOD_ANNO, PARAM_ANNO);
    }

    // BYTECODE-PROBES-1
    @Test
    void classWithNoAnnotations_returnsEmptySet() {

        byte[] classBytes =
                classWith(cw -> {
                    cw.withField("f", ConstantDescs.CD_int, ClassFile.ACC_PRIVATE);
                    cw.withMethod(
                            "m",
                            MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_int),
                            ClassFile.ACC_PUBLIC,
                            mb -> mb.withCode(CodeBuilder::return_));
                });

        assertThat(probe.annotationNames(classBytes)).isEmpty();
    }

    // BYTECODE-PROBES-3
    @Test
    void typeUseAnnotation_isNotCollected() {

        // A field `List<@TypeUse String>` whose ONLY annotation is a JSR-308 type-use annotation,
        // surfaced exclusively via RuntimeVisibleTypeAnnotations (no declaration annotation
        // anywhere).
        byte[] classBytes =
                classWith(cw ->
                        cw.withField(
                                "list",
                                ClassDesc.ofDescriptor("Ljava/util/List;"),
                                fb -> {
                                    fb.withFlags(ClassFile.ACC_PRIVATE);
                                    fb.with(
                                            SignatureAttribute.of(
                                                    fb.constantPool()
                                                            .utf8Entry(
                                                                    "Ljava/util/List<Ljava/lang/String;>;")));
                                    fb.with(
                                            RuntimeVisibleTypeAnnotationsAttribute.of(
                                                    TypeAnnotation.of(
                                                            TypeAnnotation.TargetInfo.ofField(),
                                                            List.of(
                                                                    TypeAnnotation.TypePathComponent
                                                                            .of(
                                                                                    TypeAnnotation
                                                                                            .TypePathComponent
                                                                                            .Kind
                                                                                            .TYPE_ARGUMENT,
                                                                                    0)),
                                                            annotation(TYPE_USE_ANNO))));
                                }));

        assertThat(probe.annotationNames(classBytes)).doesNotContain(TYPE_USE_ANNO).isEmpty();
    }

    // BYTECODE-PROBES-2
    @Test
    void recordComponentAnnotation_isCollected() {

        // A record whose ONLY annotation sits on a record component (declared
        // @Target(ElementType.RECORD_COMPONENT), so javac would NOT propagate it to the backing
        // field, accessor or canonical-constructor parameter). Built directly with the Class-File
        // API so the
        // annotation is surfaced exclusively through the Record attribute's component, with
        // no declaration annotation anywhere else: it MUST be collected.
        byte[] classBytes =
                recordWith(cw ->
                        cw.with(
                                RecordAttribute.of(
                                        RecordComponentInfo.of(
                                                "value",
                                                ConstantDescs.CD_int,
                                                RuntimeVisibleAnnotationsAttribute.of(
                                                        annotation(RECORD_COMPONENT_ANNO))))));

        assertThat(probe.annotationNames(classBytes)).containsExactly(RECORD_COMPONENT_ANNO);
    }

    // BYTECODE-FACADE-2
    @Test
    void malformedBytes_throwBytecodeException() {

        // Garbage that is not a class file: the probe must wrap the parse failure as
        // BytecodeException,
        // not leak a raw JDK exception (consistent with BytecodeMapper).
        byte[] garbage = {(byte) 0xCA, (byte) 0xFE, 0x00, 0x01};

        assertThatThrownBy(() -> probe.annotationNames(garbage))
                .isInstanceOf(BytecodeException.class);
    }

    /** Builds a public {@code com/example/Host} class, letting the caller add members/annotations. */
    private static byte[] classWith(Consumer<ClassBuilder> body) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName("com/example/Host"),
                        cw -> {
                            cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            cw.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            cw.withSuperclass(ConstantDescs.CD_Object);
                            body.accept(cw);
                        });
    }

    /**
     * Builds a public {@code com/example/HostRecord} record class extending {@code java/lang/Record},
     * letting the caller add the {@code Record} attribute. A record header (the {@code Record} attribute
     * + {@code java/lang/Record} supertype) is the minimum that makes the record component the genuine
     * location under test.
     */
    private static byte[] recordWith(Consumer<ClassBuilder> body) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName("com/example/HostRecord"),
                        cw -> {
                            cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            cw.withFlags(
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_FINAL
                                            | ClassFile.ACC_SUPER);
                            cw.withSuperclass(ClassDesc.ofInternalName("java/lang/Record"));
                            body.accept(cw);
                        });
    }

    private static Annotation annotation(String qName) {
        return Annotation.of(ClassDesc.ofDescriptor(desc(qName)));
    }

    private static String desc(String qName) {
        return "L" + qName.replace('.', '/') + ";";
    }
}

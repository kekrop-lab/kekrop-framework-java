package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.Annotation;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** Specification of {@link UnmodelledMemberProbe#unmodelledMembers(byte[])} (BYTECODE-PROBES-9). */
class UnmodelledMemberProbeTest {

    private final UnmodelledMemberProbe probe = new UnmodelledMemberProbe();

    // BYTECODE-PROBES-9
    @Test
    void interfaceStaticMethod_isReportedWithItsAnnotations() {
        byte[] bytes =
                typeWith(
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                        cw ->
                                method(
                                        cw,
                                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                        "job",
                                        "Lcom/example/Every;",
                                        true));

        assertThat(probe.unmodelledMembers(bytes))
                .containsExactly(new UnmodelledMember("job", List.of("com.example.Every")));
    }

    // BYTECODE-PROBES-9
    @Test
    void enumMethodAndConstructor_areReported_andClinitIsNot() {
        byte[] bytes =
                typeWith(
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_ENUM,
                        cw -> {
                            method(cw, ClassFile.ACC_PRIVATE, "<init>", "Lcom/example/A;", true);
                            method(cw, ClassFile.ACC_PUBLIC, "run", "Lcom/example/B;", false);
                            method(cw, ClassFile.ACC_STATIC, "<clinit>", "Lcom/example/C;", true);
                        });

        assertThat(probe.unmodelledMembers(bytes))
                .containsExactly(
                        new UnmodelledMember("<init>", List.of("com.example.A")),
                        new UnmodelledMember("run", List.of("com.example.B")));
    }

    // BYTECODE-PROBES-9
    @Test
    void abstractInterfaceMethod_isNotReported() {
        byte[] bytes =
                typeWith(
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                        cw -> abstractMethod(cw, "job", "Lcom/example/Every;"));

        assertThat(probe.unmodelledMembers(bytes)).isEmpty();
    }

    // BYTECODE-PROBES-9
    @Test
    void plainClass_yieldsNothing() {
        byte[] bytes =
                typeWith(
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                        cw -> method(cw, ClassFile.ACC_PUBLIC, "job", "Lcom/example/Every;", true));

        assertThat(probe.unmodelledMembers(bytes)).isEmpty();
    }

    // BYTECODE-PROBES-9
    @Test
    void visibleAndInvisibleAnnotations_areBothCollected_parameterAnnotationsAreNot() {
        byte[] bytes =
                typeWith(
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                        cw ->
                                cw.withMethod(
                                        "job",
                                        MethodTypeDesc.of(
                                                ConstantDescs.CD_void, ConstantDescs.CD_int),
                                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                        mb -> {
                                            mb.with(
                                                    RuntimeVisibleAnnotationsAttribute.of(
                                                            annotation("Lcom/example/Seen;")));
                                            mb.with(
                                                    RuntimeInvisibleAnnotationsAttribute.of(
                                                            annotation("Lcom/example/Hidden;")));
                                            mb.with(
                                                    RuntimeVisibleParameterAnnotationsAttribute.of(
                                                            List.of(
                                                                    List.of(
                                                                            annotation(
                                                                                    "Lcom/example/OnParam;")))));
                                            mb.withCode(CodeBuilder::return_);
                                        }));

        assertThat(probe.unmodelledMembers(bytes))
                .containsExactly(
                        new UnmodelledMember(
                                "job", List.of("com.example.Seen", "com.example.Hidden")));
    }

    // BYTECODE-PROBES-9
    @Test
    void bridgeMethod_isNotReported_theRealMemberIs() {
        byte[] bytes =
                typeWith(
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_ENUM,
                        cw -> {
                            method(cw, ClassFile.ACC_PUBLIC, "get", "Lcom/example/Every;", true);
                            // javac copies the real method's annotations onto the compiler-made
                            // bridge.
                            method(
                                    cw,
                                    ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_BRIDGE
                                            | ClassFile.ACC_SYNTHETIC,
                                    "get",
                                    "Lcom/example/Every;",
                                    true);
                        });

        assertThat(probe.unmodelledMembers(bytes))
                .containsExactly(new UnmodelledMember("get", List.of("com.example.Every")));
    }

    // BYTECODE-PROBES-9
    @Test
    void malformedBytes_throwBytecodeException() {
        byte[] garbage = {(byte) 0xCA, (byte) 0xFE, 0x00, 0x01};

        assertThatThrownBy(() -> probe.unmodelledMembers(garbage))
                .isInstanceOf(BytecodeException.class);
    }

    private static void method(
            ClassBuilder cw, int access, String name, String annotation, boolean visible) {
        cw.withMethod(
                name,
                MethodTypeDesc.of(ConstantDescs.CD_void),
                access,
                mb -> {
                    Annotation anno = annotation(annotation);
                    mb.with(
                            visible
                                    ? RuntimeVisibleAnnotationsAttribute.of(anno)
                                    : RuntimeInvisibleAnnotationsAttribute.of(anno));
                    mb.withCode(CodeBuilder::return_);
                });
    }

    private static void abstractMethod(ClassBuilder cw, String name, String annotation) {
        cw.withMethod(
                name,
                MethodTypeDesc.of(ConstantDescs.CD_void),
                ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                mb -> mb.with(RuntimeVisibleAnnotationsAttribute.of(annotation(annotation))));
    }

    private static Annotation annotation(String descriptor) {
        return Annotation.of(ClassDesc.ofDescriptor(descriptor));
    }

    private static byte[] typeWith(int access, Consumer<ClassBuilder> body) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName("com/example/Host"),
                        cw -> {
                            cw.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            cw.withFlags(access);
                            cw.withSuperclass(ConstantDescs.CD_Object);
                            body.accept(cw);
                        });
    }
}

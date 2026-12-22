package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A specification for {@link DeclaredMethodProbe#declaredMethods(byte[])}:
 * the cheap model-free pass MUST return each declared method's name, raw descriptor and access
 * flags <strong>verbatim</strong> from each {@code MethodModel} of the parsed class — in particular a
 * generic method's descriptor MUST come back <strong>erased</strong>, never rebuilt from its generic
 * {@code signature} — and MUST exclude {@code <init>}/{@code <clinit>} (decision).
 * <p>
 * Fixtures are raw {@code .class} bytes built directly with the Class-File API, exactly as
 * {@link AnnotationProbeTest} does, so the probe is exercised against the real
 * class-file method headers (name, descriptor, access flags) rather than against
 * anything the model layer would have decoded.
 */
class DeclaredMethodProbeTest {

    private final DeclaredMethodProbe probe = new DeclaredMethodProbe();

    // BYTECODE-PROBES-5
    @Test
    void ordinaryMethod_isCollectedVerbatim() {

        byte[] classBytes = classWith(cw -> method(cw, ClassFile.ACC_PUBLIC, "add", "(II)I", null));

        assertThat(probe.declaredMethods(classBytes))
                .containsExactly(new DeclaredMethod("add", "(II)I", ClassFile.ACC_PUBLIC));
    }

    // BYTECODE-PROBES-5
    @Test
    void genericMethod_descriptorComesBackErased_notTheGenericSignature() {

        // The motivating case: a method shaped like
        // `<E extends Enum<E>> E enumValue(String name)`. javac writes the ERASED descriptor
        // `(Ljava/lang/String;)Ljava/lang/Enum;` into the classfile's own method_info; the generic
        // shape survives only in the separate `Signature` attribute the `Signature` attribute
        // carries.
        String erasedDescriptor = "(Ljava/lang/String;)Ljava/lang/Enum;";
        String genericSignature = "<E:Ljava/lang/Enum<TE;>;>(Ljava/lang/String;)TE;";

        byte[] classBytes =
                classWith(cw ->
                        method(
                                cw,
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                "enumValue",
                                erasedDescriptor,
                                genericSignature));

        assertThat(probe.declaredMethods(classBytes))
                .containsExactly(
                        new DeclaredMethod(
                                "enumValue",
                                erasedDescriptor,
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC));
    }

    // BYTECODE-PROBES-5
    @Test
    void overloadedName_bothDescriptorsAreCollectedSeparately() {

        byte[] classBytes =
                classWith(cw -> {
                    method(cw, ClassFile.ACC_PUBLIC, "process", "(I)V", null);
                    method(cw, ClassFile.ACC_PUBLIC, "process", "(Ljava/lang/String;)V", null);
                });

        assertThat(probe.declaredMethods(classBytes))
                .containsExactly(
                        new DeclaredMethod("process", "(I)V", ClassFile.ACC_PUBLIC),
                        new DeclaredMethod(
                                "process", "(Ljava/lang/String;)V", ClassFile.ACC_PUBLIC));
    }

    // BYTECODE-PROBES-5
    @Test
    void classWithNoDeclaredMethods_returnsEmptyList() {

        byte[] classBytes =
                classWith(cw -> {
                    // no members at all
                });

        assertThat(probe.declaredMethods(classBytes)).isEmpty();
    }

    // BYTECODE-PROBES-6
    @Test
    void constructorAndStaticInitializer_areExcluded() {

        byte[] classBytes =
                classWith(cw -> {
                    method(cw, ClassFile.ACC_PUBLIC, "<init>", "()V", null);
                    method(cw, ClassFile.ACC_STATIC, "<clinit>", "()V", null);
                    method(cw, ClassFile.ACC_PUBLIC, "m", "()V", null);
                });

        assertThat(probe.declaredMethods(classBytes))
                .containsExactly(new DeclaredMethod("m", "()V", ClassFile.ACC_PUBLIC));
    }

    // BYTECODE-FACADE-2
    @Test
    void malformedBytes_throwBytecodeException() {

        byte[] garbage = {(byte) 0xCA, (byte) 0xFE, 0x00, 0x01};

        assertThatThrownBy(() -> probe.declaredMethods(garbage))
                .isInstanceOf(BytecodeException.class);
    }

    /**
     * Adds one method to {@code cw}, giving it a body whose return instruction actually matches the
     * descriptor's own return type, so the class stays well-formed.
     */
    private static void method(
            ClassBuilder cw, int access, String name, String descriptor, String signature) {
        cw.withMethod(
                name,
                MethodTypeDesc.ofDescriptor(descriptor),
                access,
                mb -> {
                    if (signature != null) {
                        mb.with(SignatureAttribute.of(mb.constantPool().utf8Entry(signature)));
                    }
                    mb.withCode(cob -> {
                        char returnKind = descriptor.charAt(descriptor.indexOf(')') + 1);
                        switch (returnKind) {
                            case 'V' -> cob.return_();
                            case 'I', 'Z', 'B', 'C', 'S' -> cob.iconst_0().ireturn();
                            // Reference type ('L'/'[') — including the generic method's erased
                            // `Enum` return.
                            default -> cob.aconst_null().areturn();
                        }
                    });
                });
    }

    /** Builds a public {@code com/example/Host} class, letting the caller add members. */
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
}

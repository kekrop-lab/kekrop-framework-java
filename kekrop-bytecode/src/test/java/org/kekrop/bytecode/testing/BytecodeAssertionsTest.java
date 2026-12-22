package org.kekrop.bytecode.testing;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The shared verifier helper accepts valid classes and rejects invalid ones with the verifier's own message. */
class BytecodeAssertionsTest {

    private static final ClassDesc BROKEN = ClassDesc.of("com.example.Broken");
    private static final ClassDesc CHILD = ClassDesc.of("com.example.Child");
    private static final ClassDesc PARENT = ClassDesc.of("com.example.Parent");
    private static final ClassDesc HOLDER = ClassDesc.of("com.example.Holder");

    @Test
    void assertValid_acceptsAClassWithAVoidMethodReturningNothing() {
        // Arrange
        byte[] bytes =
                ClassFile.of()
                        .build(
                                BROKEN,
                                cb ->
                                        cb.withMethodBody(
                                                "m",
                                                MethodTypeDesc.of(ConstantDescs.CD_void),
                                                ClassFile.ACC_PUBLIC,
                                                CodeBuilder::return_));

        // Act + Assert
        BytecodeAssertions.assertValid(bytes);
    }

    @Test
    void assertValid_rejectsAReferenceReturnInAVoidMethodWithTheVerifierMessage() {
        // Arrange
        byte[] bytes =
                ClassFile.of()
                        .build(
                                BROKEN,
                                cb ->
                                        cb.withMethodBody(
                                                "m",
                                                MethodTypeDesc.of(ConstantDescs.CD_void),
                                                ClassFile.ACC_PUBLIC,
                                                code -> code.aconst_null().areturn()));

        // Act + Assert
        assertThatThrownBy(() -> BytecodeAssertions.assertValid(bytes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The JVM verifier rejected the class")
                .hasMessageContaining("Method expects a return value in com/example/Broken::m()");
    }

    @Test
    void assertValid_rejectsAnAssignmentOfAnUnrelatedTypeAndAcceptsItOnceTheHierarchyIsGiven() {
        // Arrange: Holder.m(Child) passes its argument to a Parent parameter; that needs Child <:
        // Parent.
        byte[] child = ClassFile.of().build(CHILD, cb -> cb.withSuperclass(PARENT));
        byte[] parent =
                ClassFile.of().build(PARENT, cb -> cb.withSuperclass(ConstantDescs.CD_Object));
        byte[] holder =
                ClassFile.of()
                        .build(
                                HOLDER,
                                cb ->
                                        cb.withMethodBody(
                                                "m",
                                                MethodTypeDesc.of(ConstantDescs.CD_void, CHILD),
                                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                                code ->
                                                        code.aload(0)
                                                                .invokestatic(
                                                                        HOLDER,
                                                                        "take",
                                                                        MethodTypeDesc.of(
                                                                                ConstantDescs
                                                                                        .CD_void,
                                                                                PARENT))
                                                                .return_()));

        // Act + Assert: without the test classes the hierarchy of Child cannot be resolved
        assertThatThrownBy(() -> BytecodeAssertions.assertValid(holder))
                .isInstanceOf(AssertionError.class);
        BytecodeAssertions.assertValid(
                holder, Map.of("com/example/Child", child, "com/example/Parent", parent));
    }

    @Test
    void assertValid_resolvesTypesFromAClassLoaderResource() {
        // Arrange: a class extending a test-classpath class
        byte[] bytes =
                ClassFile.of()
                        .build(
                                CHILD,
                                cb ->
                                        cb.withSuperclass(
                                                ClassDesc.of(
                                                        BytecodeAssertionsTest.class.getName())));

        // Act + Assert
        BytecodeAssertions.assertValid(bytes, BytecodeAssertionsTest.class.getClassLoader());
    }
}

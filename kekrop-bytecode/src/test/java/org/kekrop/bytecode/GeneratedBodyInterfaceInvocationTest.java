package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Step-A happy-path specification for the write-side body back-end: a generated body invoking an
 * <em>interface</em> method (a callee whose modeled owner is a {@link KekropInterface}) is lowered to
 * {@code invokeinterface}, passes {@code BytecodeAssertions}, then loads and executes with the expected
 * result. The opcode and the interface flag are derived from the modeled callee's owner kind — no model flag
 * is invented.
 * <p>
 * Oracle is execution (BYTECODE-OPACITY-8): {@code new java.util.ArrayList().size()} dispatches
 * {@code java/util/List.size()} via {@code invokeinterface} on a real {@code ArrayList} and yields {@code 0}.
 */
@DisplayName("generated bodies invoking interface methods lower to invokeinterface and execute")
class GeneratedBodyInterfaceInvocationTest {

    // BYTECODE-CALLS-10
    @Test
    @DisplayName(
            "return new ArrayList().size() — an interface-owned callee dispatches via invokeinterface")
    void invokesInterfaceMethod() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Interface_size";

        // The modeled callee: java.util.List.size() — its owner is an interface, which is the sole
        // signal
        // selecting invokeinterface.
        KekropInterface listType =
                new KekropInterfaceBuilder("java.util.List")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        KekropPlainMethod size =
                new KekropPlainMethodBuilder("size", returnType(intType()))
                        .withOwnClass(listType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        // new java.util.ArrayList() (a real List implementation) as the receiver.
        KekropExpression receiver =
                new NewExpressionBuilder().withType(complexType("java.util.ArrayList")).build();
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(receiver)
                        .withMethod(size)
                        .build();
        KekropPlainMethod caller =
                new KekropPlainMethodBuilder("callSize", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(returnOf(call))
                        .build();

        assertThat(invokeStatic(binaryName, "callSize", caller)).isEqualTo(0);
    }

    // BYTECODE-CALLS-10
    @Test
    @DisplayName(
            "a public interface-owned callee is emitted as invokeinterface with the interface flag set")
    void publicInterfaceCalleeIsEmittedAsInvokeinterfaceWithInterfaceFlag() {
        byte[] bytes =
                writeCallerOf(
                        AccessLevel.PUBLIC, "org.kekrop.bytecode.generated.Interface_publicOpcode");

        assertSingleCall(bytes, "callSize", Opcode.INVOKEINTERFACE, "java/util/List", true);
    }

    // BYTECODE-CALLS-10
    @Test
    @DisplayName("a private method of another interface is emitted as invokeinterface, flag set")
    void privateCalleeOfAnotherInterfaceIsEmittedAsInvokeinterfaceWithInterfaceFlag() {
        byte[] bytes =
                writeCallerOf(
                        AccessLevel.PRIVATE,
                        "org.kekrop.bytecode.generated.Interface_privateOpcode");

        assertSingleCall(bytes, "callSize", Opcode.INVOKEINTERFACE, "java/util/List", true);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /**
     * Writes a class whose static {@code callSize()} returns {@code new ArrayList().size()} against a modelled
     * {@code java.util.List.size()} callee of the given access level, and verifies the bytes. The class is not
     * loaded: only the emitted opcode is under test, and a private callee is modelled on an unrelated interface.
     */
    private static byte[] writeCallerOf(AccessLevel calleeAccess, String binaryName) {
        KekropInterface listType =
                new KekropInterfaceBuilder("java.util.List")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        KekropPlainMethod size =
                new KekropPlainMethodBuilder("size", returnType(intType()))
                        .withOwnClass(listType)
                        .withAccessLevel(calleeAccess)
                        .build();
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(
                                new NewExpressionBuilder()
                                        .withType(complexType("java.util.ArrayList"))
                                        .build())
                        .withMethod(size)
                        .build();
        KekropPlainMethod caller =
                new KekropPlainMethodBuilder("callSize", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(returnOf(call))
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withOwnClass(owner(binaryName))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withStatement(
                                                new SuperConstructorInvocationBuilder().build())
                                        .build())
                        .withMethod(caller)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        return bytes;
    }

    /** Asserts the named method holds exactly one invocation instruction with the expected opcode, owner and flag. */
    private static void assertSingleCall(
            byte[] bytes,
            String methodName,
            Opcode expectedOpcode,
            String expectedOwner,
            boolean expectedInterfaceFlag) {
        MethodModel method =
                ClassFile.of().parse(bytes).methods().stream()
                        .filter(candidate ->
                                methodName.equals(candidate.methodName().stringValue()))
                        .findFirst()
                        .orElseThrow(() ->
                                new AssertionError(
                                        "no method '" + methodName + "' in the generated class"));
        List<InvokeInstruction> calls =
                method.code().orElseThrow().elementList().stream()
                        .filter(InvokeInstruction.class::isInstance)
                        .map(InvokeInstruction.class::cast)
                        .filter(call -> !"<init>".equals(call.name().stringValue()))
                        .toList();

        assertThat(calls).hasSize(1);
        assertThat(calls.getFirst().opcode()).isEqualTo(expectedOpcode);
        assertThat(calls.getFirst().owner().asInternalName()).isEqualTo(expectedOwner);
        assertThat(calls.getFirst().isInterface()).isEqualTo(expectedInterfaceFlag);
    }

    /** Builds a class with a default constructor plus the static {@code caller}, writes/verifies/loads it, and invokes it. */
    private static Object invokeStatic(
            String binaryName, String callerName, KekropPlainMethod caller) throws Exception {
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withOwnClass(owner(binaryName))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withStatement(
                                                new SuperConstructorInvocationBuilder().build())
                                        .build())
                        .withMethod(caller)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        java.lang.reflect.Method method = loaded.getDeclaredMethod(callerName);
        method.setAccessible(true);
        return method.invoke(null);
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}

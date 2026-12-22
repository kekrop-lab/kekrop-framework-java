package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.INTERFACE;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.STATIC;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.VIRTUAL;

import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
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
 * Specification: an {@code ExternalMethodInvocationExpression} whose receiver is a
 * {@link org.kekrop.model.ast.expression.super_.SuperExpression} lowers to {@code invokespecial} on the node's
 * declared owner (BYTECODE-CALLS-1), so a generated override can call back into an
 * <em>external</em> supertype — the common case, since {@code java.lang.Object} is always external.
 * <p>
 * <strong>Oracle is execution</strong> and it discriminates super-dispatch from virtual dispatch by
 * construction: each generated body overrides the very method it super-calls, so a wrongful
 * {@code invokevirtual}/{@code invokeinterface} would recurse into the override forever
 * ({@code StackOverflowError}) instead of reaching the supertype implementation. Every case also passes the JDK verifier through
 * {@code BytecodeAssertions} before it is loaded.
 * <p>
 * That behavioral discrimination rests on an <em>implicit</em> fixture property (the override calls the method
 * it overrides), which a later rename would silently dissolve — leaving a passing but empty oracle. Each executed
 * case therefore also asserts the emitted instruction directly (opcode, owner, interface flag), so the intent is
 * pinned structurally as well as behaviorally.
 */
@DisplayName("an external super.m() lowers to invokespecial and executes")
class GeneratedBodyExternalSuperInvocationTest {

    // BYTECODE-CALLS-1, BYTECODE-CALLS-5, BYTECODE-CALLS-6
    @Test
    @DisplayName(
            "class owner: toString() returning super.toString() reaches Object.toString(), not itself")
    void externalSuperCallOnClassOwnerLowersToInvokespecial() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ExternalSuper_toString";

        // super.toString() on java.lang.Object — an external superclass by definition (the model
        // never owns it).
        KekropExpression superToString =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(new SuperExpressionBuilder().build())
                        .withOwnerType(complexType("java.lang.Object"))
                        .withMethodName("toString")
                        .withReturnType(returnType(complexType("java.lang.String")))
                        .build();
        KekropPlainMethod override =
                new KekropPlainMethodBuilder(
                                "toString", returnType(complexType("java.lang.String")))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returnOf(superToString))
                        .build();

        KekropPlainClass model = classBuilder(binaryName).withMethod(override).build();
        byte[] bytes = writeVerified(model, resolverReturning(VIRTUAL));

        // Structural oracle: the single call in the body is invokespecial on the named class owner,
        // not flagged
        // as an interface member.
        assertSingleCall(bytes, "toString", Opcode.INVOKESPECIAL, "java/lang/Object", false);

        Object result = invokeOnInstance(binaryName, "toString", bytes);

        // Object.toString() is "<binary name>@<hex hash>"; reaching it at all proves the dispatch
        // was
        // non-virtual (an invokevirtual would have re-entered this very override).
        assertThat((String) result).startsWith(binaryName + "@");
    }

    // BYTECODE-CALLS-6
    @Test
    @DisplayName(
            "interface owner: reversed() returning Comparator.super.reversed() reaches the default method")
    void externalSuperCallOnInterfaceOwnerLowersToInvokespecialWithTheInterfaceFlag()
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ExternalSuper_reversed";
        String comparatorName = Comparator.class.getName();

        // Comparator.super.reversed(): the qualified interface-super form. The owner is named
        // explicitly by the
        // node, and the resolver reporting INTERFACE is what flags the constant-pool reference as
        // an interface
        // member — required by invokespecial on an interface method (JVMS §4.4.2).
        KekropExpression superReversed =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(new SuperExpressionBuilder().build())
                        .withOwnerType(complexType(comparatorName))
                        .withMethodName("reversed")
                        .withReturnType(returnType(complexType(comparatorName)))
                        .build();
        KekropPlainMethod override =
                new KekropPlainMethodBuilder("reversed", returnType(complexType(comparatorName)))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returnOf(superReversed))
                        .build();

        // The interface must be a DIRECT superinterface of the caller, otherwise invokespecial on
        // it is an
        // IncompatibleClassChangeError at link time.
        KekropPlainClass model =
                classBuilder(binaryName)
                        .withInterface(complexType(comparatorName))
                        .withMethod(override)
                        .build();
        byte[] bytes = writeVerified(model, resolverReturning(INTERFACE));

        // Structural oracle: invokespecial on the interface owner, with the constant-pool interface
        // flag set.
        assertSingleCall(bytes, "reversed", Opcode.INVOKESPECIAL, "java/util/Comparator", true);

        Object result = invokeOnInstance(binaryName, "reversed", bytes);

        // Comparator.reversed() hands back a reversing view over the receiver; reaching it proves
        // the call did
        // not dispatch back into this override.
        assertThat(result).isInstanceOf(Comparator.class);
    }

    // BYTECODE-CALLS-6
    @Test
    @DisplayName(
            "a STATIC resolution combined with a super receiver fails fast (a super call is an instance call)")
    void staticKindWithSuperReceiverFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.ExternalSuper_staticConflict";

        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(new SuperExpressionBuilder().build())
                        .withOwnerType(complexType("java.lang.Object"))
                        .withMethodName("hashCode")
                        .withReturnType(returnType(intType()))
                        .build();
        KekropPlainClass model =
                classBuilder(binaryName)
                        .withMethod(instanceIntMethod(binaryName, "callHashCode", call))
                        .build();

        assertThatThrownBy(() ->
                        new BytecodeMapper()
                                .write(
                                        model,
                                        WriteOptions.defaults()
                                                .withExternalCallResolver(
                                                        resolverReturning(STATIC))))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("STATIC");
    }

    // BYTECODE-CALLS-6
    @Test
    @DisplayName("an instance external invocation without a receiver fails fast")
    void instanceKindWithoutReceiverFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.ExternalSuper_noReceiver";

        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(complexType("java.lang.Object"))
                        .withMethodName("hashCode")
                        .withReturnType(returnType(intType()))
                        .build();
        KekropPlainClass model =
                classBuilder(binaryName)
                        .withMethod(instanceIntMethod(binaryName, "callHashCode", call))
                        .build();

        assertThatThrownBy(() ->
                        new BytecodeMapper()
                                .write(
                                        model,
                                        WriteOptions.defaults()
                                                .withExternalCallResolver(
                                                        resolverReturning(VIRTUAL))))
                .isInstanceOf(BytecodeException.class);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** A stub resolver that returns {@code kind} for any invocation — the per-kind oracle seam. */
    private static ExternalCallResolver resolverReturning(ExternalCallKind kind) {
        return invocation -> kind;
    }

    /** A public class with a public default constructor, ready for the case's own methods. */
    private static KekropPlainClassBuilder classBuilder(String binaryName) {
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withOwnClass(owner(binaryName))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(new SuperConstructorInvocationBuilder().build())
                                .build());
    }

    /** A public instance {@code int} method whose single statement returns {@code call}. */
    private static KekropPlainMethod instanceIntMethod(
            String binaryName, String name, KekropExpression call) {
        return new KekropPlainMethodBuilder(name, returnType(intType()))
                .withOwnClass(owner(binaryName))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(returnOf(call))
                .build();
    }

    /** Writes the model through the resolver-aware facade and checks the bytes with {@code BytecodeAssertions}. */
    private static byte[] writeVerified(KekropPlainClass model, ExternalCallResolver resolver) {
        // A fully generated class has no opaque body, so no original bytes are supplied.
        byte[] bytes =
                new BytecodeMapper()
                        .write(model, WriteOptions.defaults().withExternalCallResolver(resolver));
        BytecodeAssertions.assertValid(bytes);
        return bytes;
    }

    /**
     * Asserts that {@code methodName}'s body holds exactly one method-invocation instruction and that it is the
     * expected opcode / owner / interface flag. This pins the emitter's intent independently of the fixture's
     * "the override calls the method it overrides" property, which execution alone relies on.
     */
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
                        .toList();

        assertThat(calls).hasSize(1);
        assertThat(calls.getFirst().opcode()).isEqualTo(expectedOpcode);
        assertThat(calls.getFirst().owner().asInternalName()).isEqualTo(expectedOwner);
        assertThat(calls.getFirst().isInterface()).isEqualTo(expectedInterfaceFlag);
    }

    /** Loads {@code bytes}, instantiates the class and invokes its no-arg method {@code name}. */
    private static Object invokeOnInstance(String binaryName, String name, byte[] bytes)
            throws Exception {
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        java.lang.reflect.Method method = loaded.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(instance);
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

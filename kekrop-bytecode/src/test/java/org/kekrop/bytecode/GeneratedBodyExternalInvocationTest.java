package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.INTERFACE;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.STATIC;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.VIRTUAL;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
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
 * Specification for the {@link ExternalCallResolver} SPI seam plus the
 * lowering of {@link ExternalMethodInvocationExpression} in the write-side body back-end
 * (BYTECODE-CALLS-1).
 * <p>
 * The model node deliberately carries <strong>no {@code static} flag and no "owner is an interface"
 * mark</strong>, so the invoke opcode cannot be derived from the model alone. The opcode is therefore
 * supplied by an {@link ExternalCallResolver}: the emitter lowers the receiver (for the instance kinds)
 * and the arguments left-to-right, builds the owner internal name and the method descriptor from the
 * node (via {@code TypeMapper} / {@code DescriptorErasure}), and selects the opcode from the resolved
 * {@link ExternalCallKind} — {@code STATIC} → {@code invokestatic}, {@code VIRTUAL} → {@code invokevirtual},
 * {@code INTERFACE} → {@code invokeinterface} with {@code isInterface = (kind == INTERFACE)}.
 * <p>
 * The resolver is threaded in through the write options
 * {@code WriteOptions.withExternalCallResolver(...)} with {@code BytecodeMapper.write(model, WriteOptions)}; the existing {@code write} paths use a
 * default fail-fast resolver, so an external invocation reached without an explicit resolver still fails
 * fast (no opcode invented).
 * <p>
 * <strong>Oracle is execution</strong> (BYTECODE-OPACITY-8): each generated body invokes a
 * real JDK method (no user classpath needed), passes {@code BytecodeAssertions}, then loads and executes.
 * A stub resolver returns a fixed kind per case — exactly the seam the engine fills in later by inspecting
 * the real external class.
 */
@DisplayName("external method invocations lower via the ExternalCallResolver SPI and execute")
class GeneratedBodyExternalInvocationTest {

    // BYTECODE-CALLS-1
    @Test
    @DisplayName("STATIC kind -> invokestatic: Math.abs(-5) executes to 5")
    void externalStaticCallLowersToInvokestatic() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ExternalStatic_abs";

        // java.lang.Math.abs(int) : a static external callee. No receiver; one int argument.
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(complexType("java.lang.Math"))
                        .withMethodName("abs")
                        .withReturnType(returnType(intType()))
                        .withParameterType(intType())
                        .withArgument(intLiteral(-5))
                        .build();
        KekropPlainMethod caller = staticIntCaller(binaryName, "callAbs", call);

        assertThat(invokeStatic(binaryName, "callAbs", caller, resolverReturning(STATIC)))
                .isEqualTo(5);
    }

    // BYTECODE-CALLS-1
    @Test
    @DisplayName("VIRTUAL kind -> invokevirtual: \"hello\".length() executes to 5")
    void externalVirtualCallLowersToInvokevirtual() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ExternalVirtual_length";

        // java.lang.String.length() : a virtual external callee. Receiver is a String literal; no
        // arguments.
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(stringLiteral("hello"))
                        .withOwnerType(complexType("java.lang.String"))
                        .withMethodName("length")
                        .withReturnType(returnType(intType()))
                        .build();
        KekropPlainMethod caller = staticIntCaller(binaryName, "callLength", call);

        assertThat(invokeStatic(binaryName, "callLength", caller, resolverReturning(VIRTUAL)))
                .isEqualTo(5);
    }

    // BYTECODE-CALLS-1
    @Test
    @DisplayName(
            "INTERFACE kind -> invokeinterface (isInterface=true): new ArrayList().size() executes to 0")
    void externalInterfaceCallLowersToInvokeinterface() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ExternalInterface_size";

        // java.util.List.size() : an interface external callee. Receiver is a real List
        // implementation.
        KekropExpression receiver =
                new NewExpressionBuilder().withType(complexType("java.util.ArrayList")).build();
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(receiver)
                        .withOwnerType(complexType("java.util.List"))
                        .withMethodName("size")
                        .withReturnType(returnType(intType()))
                        .build();
        KekropPlainMethod caller = staticIntCaller(binaryName, "callSize", call);

        assertThat(invokeStatic(binaryName, "callSize", caller, resolverReturning(INTERFACE)))
                .isEqualTo(0);
    }

    // BYTECODE-CALLS-1
    @Test
    @DisplayName(
            "statement position -> the discarded void result keeps the stack balanced: "
                    + "new ArrayList().clear(); runs and the method still returns 42")
    void externalVoidCallInStatementPositionLowersAndBalancesTheStack() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ExternalVoid_statement";

        // java.util.ArrayList.clear() : a void external callee invoked as a bare
        // expression-statement (its
        // result is discarded, not returned). A fresh ArrayList is the receiver; clear() returns
        // void, so a
        // correctly lowered statement leaves nothing on the operand stack — the verifier's
        // stack-balance
        // check is the oracle for the discard (a spurious pop would underflow; a leftover value
        // would unbalance).
        KekropExpression voidStatementCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(
                                new NewExpressionBuilder()
                                        .withType(complexType("java.util.ArrayList"))
                                        .build())
                        .withOwnerType(complexType("java.util.ArrayList"))
                        .withMethodName("clear")
                        .withReturnType(returnType(voidType()))
                        .build();
        // The body lowers the external void call as a STATEMENT (the new branch under test), then
        // returns a
        // constant so the method's normal completion is observable. Without a StatementEmitter
        // branch, a statement-position external
        // invocation hits its fail-fast; this case pins that branch.
        KekropPlainMethod caller =
                new KekropPlainMethodBuilder("callClear", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(voidStatementCall)
                        .withStatement(returnOf(intLiteral(42)))
                        .build();

        assertThat(invokeStatic(binaryName, "callClear", caller, resolverReturning(VIRTUAL)))
                .isEqualTo(42);
    }

    @Test
    @DisplayName("the resolver is consulted with the invocation node being lowered")
    void resolverIsConsultedWithTheInvocationNode() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ExternalStatic_consult";

        ExternalMethodInvocationExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(complexType("java.lang.Math"))
                        .withMethodName("abs")
                        .withReturnType(returnType(intType()))
                        .withParameterType(intType())
                        .withArgument(intLiteral(-7))
                        .build();
        KekropPlainMethod caller = staticIntCaller(binaryName, "callAbs", call);

        AtomicReference<ExternalMethodInvocationExpression> seen = new AtomicReference<>();
        ExternalCallResolver capturing =
                invocation -> {
                    seen.set(invocation);
                    return STATIC;
                };

        assertThat(invokeStatic(binaryName, "callAbs", caller, capturing)).isEqualTo(7);
        // The emitter must hand the resolver the very node it is lowering, so the engine can
        // inspect the
        // external class it names.
        assertThat(seen.get()).isSameAs(call);
    }

    @Test
    @DisplayName(
            "an external <init> invocation fails fast regardless of the resolved kind (out of scope)")
    void externalConstructorInvocationFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.ExternalCtor_fail";

        // A constructor invocation (<init>) is out of scope and must fail fast by method name, not
        // be
        // emitted as a plain invoke even when a resolver hands back a kind. The surrounding shape
        // mirrors the
        // working cases; only the "<init>" name is the trigger under test.
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(
                                new NewExpressionBuilder()
                                        .withType(complexType("java.lang.Object"))
                                        .build())
                        .withOwnerType(complexType("java.lang.Object"))
                        .withMethodName("<init>")
                        .withReturnType(returnType(intType()))
                        .build();
        KekropPlainClass model =
                generatedClass(binaryName, staticIntCaller(binaryName, "callCtor", call));

        assertThatThrownBy(() ->
                        new BytecodeMapper()
                                .write(
                                        model,
                                        WriteOptions.defaults()
                                                .withExternalCallResolver(
                                                        resolverReturning(VIRTUAL))))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-CALLS-2
    @Test
    @DisplayName(
            "write without an explicit resolver fails fast on an external invocation (default is fail-fast)")
    void writeWithoutResolverFailsFastOnExternalInvocation() {
        String binaryName = "org.kekrop.bytecode.generated.ExternalNoResolver_fail";

        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(complexType("java.lang.Math"))
                        .withMethodName("abs")
                        .withReturnType(returnType(intType()))
                        .withParameterType(intType())
                        .withArgument(intLiteral(-5))
                        .build();
        KekropPlainClass model =
                generatedClass(binaryName, staticIntCaller(binaryName, "callAbs", call));

        // The plain write(model) path threads a default fail-fast resolver: no opcode is invented
        // for an
        // external call when the caller supplies no resolver.
        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-CALLS-2
    @Test
    @DisplayName(
            "write(model, originalBytes) without an explicit resolver also fails fast on an external invocation")
    void writeWithOriginalBytesOverloadWithoutResolverFailsFastOnExternalInvocation() {
        String binaryName = "org.kekrop.bytecode.generated.ExternalNoResolver_bytesOverload";

        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(complexType("java.lang.Math"))
                        .withMethodName("abs")
                        .withReturnType(returnType(intType()))
                        .withParameterType(intType())
                        .withArgument(intLiteral(-5))
                        .build();
        KekropPlainClass model =
                generatedClass(binaryName, staticIntCaller(binaryName, "callAbs", call));

        // The two-argument overload delegates with the same default fail-fast resolver as
        // write(model).
        assertThatThrownBy(() ->
                        new BytecodeMapper().write(model, WriteOptions.ofOriginalBytes(nothing())))
                .isInstanceOf(BytecodeException.class);
    }

    @Test
    @DisplayName("ExternalCallKind declares exactly STATIC, VIRTUAL and INTERFACE")
    void externalCallKindDeclaresStaticVirtualInterface() {
        assertThat(ExternalCallKind.values()).containsExactlyInAnyOrder(STATIC, VIRTUAL, INTERFACE);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** A stub resolver that returns {@code kind} for any invocation — the per-kind oracle seam. */
    private static ExternalCallResolver resolverReturning(ExternalCallKind kind) {
        return invocation -> kind;
    }

    /** A static {@code int} method whose single statement returns {@code call}. */
    private static KekropPlainMethod staticIntCaller(
            String binaryName, String name, KekropExpression call) {
        return new KekropPlainMethodBuilder(name, returnType(intType()))
                .withOwnClass(owner(binaryName))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(returnOf(call))
                .build();
    }

    /** A plain class with a public default constructor plus {@code caller}. */
    private static KekropPlainClass generatedClass(String binaryName, KekropPlainMethod caller) {
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withOwnClass(owner(binaryName))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withStatement(new SuperConstructorInvocationBuilder().build())
                                .build())
                .withMethod(caller)
                .build();
    }

    /** Builds the class, writes it through the resolver-aware facade, verifies, loads and invokes {@code callerName}. */
    private static Object invokeStatic(
            String binaryName,
            String callerName,
            KekropPlainMethod caller,
            ExternalCallResolver resolver)
            throws Exception {
        KekropPlainClass model = generatedClass(binaryName, caller);

        // A fully generated class has no opaque body, so no original bytes are supplied; the third
        // argument
        // is the SPI seam under test.
        byte[] bytes =
                new BytecodeMapper()
                        .write(model, WriteOptions.defaults().withExternalCallResolver(resolver));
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

    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }

    /**
     * A null the data-flow inspection cannot see through: the fail-fast test passes it on purpose, and a literal
     * {@code null} would be reported as a violated parameter contract.
     */
    private static <T> T nothing() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }
}

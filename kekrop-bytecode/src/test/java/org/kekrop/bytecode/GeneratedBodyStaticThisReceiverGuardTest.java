package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind.VIRTUAL;

import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.LoadInstruction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.bytecode.write.ExternalCallResolver.ExternalCallKind;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.thisconstructorinvocation.ThisConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification: a {@code this} / {@code super} receiver inside a <strong>static</strong> enclosing
 * member is rejected fail-fast with a {@link BytecodeException} at generation time, instead of being lowered
 * to an unconditional {@code ALOAD 0} — in a static method local slot 0 holds the <em>first parameter</em>,
 * not {@code this}.
 * <p>
 * Why fail-fast rather than "let the verifier catch it": when the first parameter happens to be
 * reference-compatible with the class, the wrong-object body passes verification and silently misbehaves at
 * run time; the loud case only yields a {@code VerifyError} naming neither the handler nor the method.
 * <p>
 * Slot 0 is reached from two places, and both are covered here. Through the {@code this}/{@code super}
 * <em>receiver</em> branches of {@code ExpressionEmitter}, shared by both call paths
 * ({@code MethodInvocationExpression} and {@code ExternalMethodInvocationExpression}) and by field access — a
 * {@code this} receiver on the modeled call path, a {@code super} receiver on the external call path, a
 * {@code this.field} read, and a {@code <clinit>} case. And through the explicit constructor invocation in
 * {@code StatementEmitter}, whose {@code aload_0} is emitted directly — a {@code super()} statement in a
 * {@code static} method and a {@code this()} statement in a {@code <clinit>}. Both routes call the one guard
 * on {@code LoweringContext}; this list enumerates what is verified, it is not a proof of exhaustiveness.
 * <p>
 * One case is the <strong>positive control</strong>: an instance method must still lower {@code ALOAD 0},
 * verify, and execute — the guard must not be over-broad.
 */
@DisplayName("a this/super receiver in a static context fails fast")
class GeneratedBodyStaticThisReceiverGuardTest {

    // BYTECODE-CONSTRUCTORS-10
    @Test
    @DisplayName("modeled call path: static method with `return this.value()` fails fast")
    void thisReceiverOnModeledCallPathInStaticMethodFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.StaticThis_modeledCall";

        KekropPlainMethod value =
                new KekropPlainMethodBuilder("value", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returnOf(intLiteral(42)))
                        .build();
        // return this.value(); — inside a *static* caller, so slot 0 is not `this`.
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withMethod(value)
                        .build();
        KekropPlainMethod caller = staticIntMethod(binaryName, "callValue", returnOf(call));

        KekropPlainClass model =
                classBuilder(binaryName).withMethod(value).withMethod(caller).build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("callValue");
    }

    // BYTECODE-CONSTRUCTORS-10
    @Test
    @DisplayName("external call path: static method with `return super.hashCode()` fails fast")
    void superReceiverOnExternalCallPathInStaticMethodFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.StaticThis_externalCall";

        // super.hashCode() on java.lang.Object — the external call path; the receiver is still slot
        // 0.
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(new SuperExpressionBuilder().build())
                        .withOwnerType(complexType("java.lang.Object"))
                        .withMethodName("hashCode")
                        .withReturnType(returnType(intType()))
                        .build();
        KekropPlainMethod caller = staticIntMethod(binaryName, "callHashCode", returnOf(call));

        KekropPlainClass model = classBuilder(binaryName).withMethod(caller).build();

        assertThatThrownBy(() ->
                        new BytecodeMapper()
                                .write(
                                        model,
                                        WriteOptions.defaults()
                                                .withExternalCallResolver(
                                                        resolverReturning(VIRTUAL))))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("callHashCode");
    }

    // BYTECODE-CONSTRUCTORS-10
    @Test
    @DisplayName("field-access path: static method with `return this.x` fails fast")
    void thisFieldAccessInStaticMethodFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.StaticThis_fieldAccess";

        KekropClassField x = instanceIntField("x");
        KekropPlainMethod reader = staticIntMethod(binaryName, "readX", returnOf(readThisField(x)));

        KekropPlainClass model = classBuilder(binaryName).withField(x).withMethod(reader).build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("readX");
    }

    // BYTECODE-CONSTRUCTORS-10
    @Test
    @DisplayName("<clinit>: a this receiver in a static initializer fails fast")
    void thisReceiverInStaticInitializerFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.StaticThis_clinit";

        KekropPlainMethod value =
                new KekropPlainMethodBuilder("value", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returnOf(intLiteral(42)))
                        .build();
        // A bare `this.value();` statement inside <clinit> — there is no receiver in a static
        // initializer.
        KekropStatement call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withMethod(value)
                        .build();
        KekropStaticInitializer staticInitializer =
                new KekropStaticInitializerBuilder()
                        .withOwnClass(owner(binaryName))
                        // A static initializer is modeled as PUBLIC STATIC (the model rejects any
                        // other access level).
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(call)
                        .build();

        KekropPlainClass model =
                classBuilder(binaryName)
                        .withMethod(value)
                        .withStaticInitializer(staticInitializer)
                        .build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                // The message names the static initializer; matched case-insensitively so its exact
                // wording
                // ("<clinit>" vs "static initializer") stays the implementer's choice.
                .hasMessageFindingMatch("(?i)static");
    }

    // BYTECODE-CONSTRUCTORS-10
    @Test
    @DisplayName(
            "explicit constructor invocation: `super();` as a statement in a static method fails fast")
    void superConstructorInvocationInStaticMethodFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.StaticThis_superCtorCall";

        // super(); as a plain statement of a *static* method — StatementEmitter emits its `aload_0`
        // directly,
        // so this shape reaches slot 0 without passing through the ExpressionEmitter receiver
        // branches.
        KekropPlainMethod caller =
                staticIntMethod(
                        binaryName,
                        "callSuperCtor",
                        new SuperConstructorInvocationBuilder().build());

        KekropPlainClass model = classBuilder(binaryName).withMethod(caller).build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("callSuperCtor");
    }

    // BYTECODE-CONSTRUCTORS-10
    @Test
    @DisplayName(
            "explicit constructor invocation: `this();` as a statement in a <clinit> fails fast")
    void thisConstructorInvocationInStaticInitializerFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.StaticThis_thisCtorCall";

        KekropStaticInitializer staticInitializer =
                new KekropStaticInitializerBuilder()
                        .withOwnClass(owner(binaryName))
                        // A static initializer is modeled as PUBLIC STATIC (the model rejects any
                        // other access level).
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new ThisConstructorInvocationBuilder().build())
                        .build();

        KekropPlainClass model =
                classBuilder(binaryName).withStaticInitializer(staticInitializer).build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                // Matched case-insensitively so the exact wording stays the implementer's choice.
                .hasMessageFindingMatch("(?i)static");
    }

    @Test
    @DisplayName("positive control: an instance method still lowers ALOAD 0, verifies and executes")
    void instanceMethodStillLowersAloadZeroAndExecutes() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.StaticThis_instanceControl";

        KekropClassField x = instanceIntField("x");
        // this.x = 42; in <init> — the constructor path is an instance context too (slot 0 is
        // `this`).
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(readThisField(x))
                                        .withValue(intLiteral(42))
                                        .build())
                        .build();
        KekropPlainMethod getX =
                new KekropPlainMethodBuilder("getX", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returnOf(readThisField(x)))
                        .build();

        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(x)
                        .withConstructor(constructor)
                        .withMethod(getX)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);

        BytecodeAssertions.assertValid(bytes);
        assertThat(aloadZeroCount(bytes, "getX")).isEqualTo(1);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("getX").invoke(instance)).isEqualTo(42);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** A stub resolver that returns {@code kind} for any external invocation. */
    private static ExternalCallResolver resolverReturning(ExternalCallKind kind) {
        return invocation -> kind;
    }

    /** A public class with a public default constructor, ready for the case's own members. */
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

    /** A public {@code static int} method whose body is {@code body}. */
    private static KekropPlainMethod staticIntMethod(
            String binaryName, String name, KekropStatement body) {
        return new KekropPlainMethodBuilder(name, returnType(intType()))
                .withOwnClass(owner(binaryName))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(body)
                .build();
    }

    private static KekropClassField instanceIntField(String name) {
        return new KekropClassFieldBuilder(name, intType())
                .withAccessLevel(AccessLevel.PUBLIC)
                .build();
    }

    private static KekropExpression readThisField(KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(new ThisExpressionBuilder().build())
                .withField(field)
                .build();
    }

    /** Counts the {@code ALOAD 0} instructions in {@code methodName}'s body. */
    private static long aloadZeroCount(byte[] bytes, String methodName) {
        MethodModel method =
                ClassFile.of().parse(bytes).methods().stream()
                        .filter(candidate ->
                                methodName.equals(candidate.methodName().stringValue()))
                        .findFirst()
                        .orElseThrow(() ->
                                new AssertionError(
                                        "no method '" + methodName + "' in the generated class"));
        return method.code().orElseThrow().elementList().stream()
                .filter(LoadInstruction.class::isInstance)
                .map(LoadInstruction.class::cast)
                .filter(insn -> insn.typeKind() == TypeKind.REFERENCE && insn.slot() == 0)
                .count();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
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

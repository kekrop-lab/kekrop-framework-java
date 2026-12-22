package org.kekrop.engine.gap3b;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.conditional.ConditionalExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Shared model-AST builder for the <b>capture VERIFY</b> fixtures.
 * It complements {@link Gap3bCaptureBodies} with the shapes the verify pass exercises beyond the two
 * happy-path oracles the impl already carries:
 * <ul>
 *   <li><b>Enclosing-instance capture (fail-closed).</b> Three factories whose {@code produce()} references
 *       the enclosing <i>instance</i> — a bare {@code this}
 *       ({@link org.kekrop.model.ast.expression.this_.ThisExpression ThisExpression}), an enclosing instance
 *       field ({@link org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression
 *       FieldAccessorExpression} on a {@code this} receiver), and an enclosing instance-method call
 *       ({@link org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression
 *       MethodInvocationExpression}). The model cannot denote an enclosing {@code this} distinct from the
 * satellite's own {@code this}, so each must be <b>rejected fast</b> by the engine's capture
 *       analysis, never captured or miscompiled.</li>
 *   <li><b>Multiple captures.</b> A body capturing <i>two</i> enclosing values (a local and a parameter) used
 *       in a non-commutative computation ({@code x - p}), so a swap of the two synthetic constructor
 *       parameters would be observable at runtime.</li>
 *   <li><b>Capture nested deeper.</b> A captured reference buried inside a
 *       {@link org.kekrop.model.ast.expression.conditional.ConditionalExpression ConditionalExpression} and
 *       inside an {@link org.kekrop.model.ast.statement.if_.IfStatement IfStatement} branch — not a flat
 *       return — which must still desugar and execute correctly.</li>
 * </ul>
 * <p>
 * As in {@link Gap3bCaptureBodies} the anonymous body is modeled under a neutral placeholder qName (the engine
 * owns the {@code Outer$anonN} naming) and the {@code new} node carries no constructor arguments (captures
 * are the engine's synthesized constructor arguments, not user super-arguments).
 */
final class Gap3bCaptureVerifyBodies {

    /** The neutral placeholder qName for the anonymous body; the engine must synthesize {@code Outer$anonN}. */
    @NotNull
    static final String BODY_PLACEHOLDER_QNAME =
            "org.kekrop.engine.gap3b.VerifyAnonymousBodyPlaceholder";

    /** The name of the factory method built on the outer class; the oracle invokes it as the call site. */
    @NotNull static final String FACTORY_METHOD = "make";

    /** The name of the single abstract method the hoisted body implements; the oracle invokes it. */
    @NotNull static final String BODY_METHOD = "produce";

    /** The captured enclosing local ({@code int x}) in the multi-capture and nested-capture factories. */
    @NotNull static final String CAPTURED_LOCAL_NAME = "x";

    /** The captured enclosing parameter ({@code int p}) in the multi-capture factory. */
    @NotNull static final String CAPTURED_PARAMETER_NAME = "p";

    private Gap3bCaptureVerifyBodies() {}

    // --- Enclosing-instance capture (each must be rejected fast)
    // --------------------------------------

    /**
     * Builds {@code public static <supertype> make() { return new <supertype>(){ int produce(){ return this; }
     * }; }} — {@code produce()} returns a bare {@link org.kekrop.model.ast.expression.this_.ThisExpression}, an
     * enclosing-instance reference the model cannot denote distinct from the satellite's own {@code this}. The
     * engine must reject it fast.
     */
    @NotNull
    static KekropPlainMethod enclosingThisCaptureFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName) {
        KekropExpression enclosingThis = new ThisExpressionBuilder().build();
        return noArgFactory(outerSnapshot, supertypeQName, anonBody(returnOf(enclosingThis)));
    }

    /**
     * Builds {@code public static <supertype> make() { return new <supertype>(){ int produce(){ return
     * this.enclosingField; } }; }} — {@code produce()} reads an enclosing instance field through a
     * {@link org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression} on a {@code this} receiver.
     * The engine must reject it fast.
     */
    @NotNull
    static KekropPlainMethod enclosingFieldCaptureFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName) {
        KekropClassField enclosingField =
                new KekropClassFieldBuilder(
                                "enclosingField",
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();
        KekropExpression fieldRead =
                new FieldAccessorExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withField(enclosingField)
                        .build();
        return noArgFactory(outerSnapshot, supertypeQName, anonBody(returnOf(fieldRead)));
    }

    /**
     * Builds {@code public static <supertype> make() { return new <supertype>(){ int produce(){ return
     * enclosingMethod(); } }; }} — {@code produce()} calls an enclosing instance method through a
     * {@link org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression} (unqualified receiver). The
     * engine must reject it fast.
     */
    @NotNull
    static KekropPlainMethod enclosingMethodCaptureFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName) {
        // A stub target method reference: the capture analysis rejects on the
        // MethodInvocationExpression shape
        // itself, never inspecting the referenced method, so a header-only plain method suffices.
        KekropPlainMethod enclosingMethod =
                new KekropPlainMethodBuilder("enclosingMethod", intReturn())
                        .withOwnClass(new KekropPlainClassBuilder(BODY_PLACEHOLDER_QNAME).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        KekropExpression call =
                new MethodInvocationExpressionBuilder().withMethod(enclosingMethod).build();
        return noArgFactory(outerSnapshot, supertypeQName, anonBody(returnOf(call)));
    }

    // --- Multiple captures
    // ---------------------------------------------------------------------------

    /**
     * Builds {@code public static <supertype> make(int p) { int x = localValue; return new <supertype>(){ int
     * produce(){ return x - p; } }; }} — {@code produce()} captures <b>two</b> enclosing values, a local
     * {@code x} and a parameter {@code p}, in the non-commutative expression {@code x - p}.
     * <p>
     * The capture desugar must synthesize {@code val$x} and {@code val$p} (in that first-seen order), a two-parameter
     * synthetic constructor {@code (int val$x, int val$p)}, rewrite {@code x - p} to
     * {@code this.val$x - this.val$p}, and pass {@code (x, p)} at the {@code new} site. Because subtraction is
     * order-sensitive, a swap of the two synthetic parameters would flip the runtime result — so the oracle
     * observing {@code localValue - argument} pins both the flow-through and the parameter order.
     *
     * @param outerSnapshot  a snapshot of the outer class being created (supplies the owner name)
     * @param supertypeQName the anonymous class's declared supertype {@code T}
     * @param localValue     the constant assigned to the captured local {@code x}
     */
    @NotNull
    static KekropPlainMethod twoCaptureSubtractionFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int localValue) {
        KekropLocalVariable capturedLocal = intLocal(CAPTURED_LOCAL_NAME);
        KekropMethodParameter capturedParameter = intParameter(CAPTURED_PARAMETER_NAME);

        VariableDefinitionStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(capturedLocal)
                        .withInitializer(intLiteral(localValue))
                        .build();

        // `x - p` — first-seen order is x then p, fixing the synthetic constructor parameter order.
        KekropExpression subtraction =
                new BinaryOperationExpressionBuilder()
                        .withLeft(localRead(capturedLocal))
                        .withOperator(BinaryOperator.MINUS)
                        .withRight(
                                new MethodParameterReferenceExpressionBuilder()
                                        .withMethodParameter(capturedParameter)
                                        .build())
                        .build();

        return new KekropPlainMethodBuilder(FACTORY_METHOD, complexReturn(supertypeQName))
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withParameter(capturedParameter)
                .withStatement(defineLocal)
                .withStatement(
                        returnOf(creationOf(supertypeQName, anonBody(returnOf(subtraction)))))
                .build();
    }

    // --- Capture nested deeper
    // -----------------------------------------------------------------------

    /**
     * Builds {@code public static <supertype> make() { int x = localValue; return new <supertype>(){ int
     * produce(){ return (x > 0) ? x : -1; } }; }} — the capture of {@code x} sits inside a
     * {@link org.kekrop.model.ast.expression.conditional.ConditionalExpression} (in both the condition and the
     * true branch), not a flat return. With a positive {@code localValue} the ternary selects {@code x}, so the
     * oracle observes {@code localValue}.
     */
    @NotNull
    static KekropPlainMethod conditionalCaptureFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int localValue) {
        KekropLocalVariable capturedLocal = intLocal(CAPTURED_LOCAL_NAME);
        VariableDefinitionStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(capturedLocal)
                        .withInitializer(intLiteral(localValue))
                        .build();

        // `(x > 0) ? x : -1` — x is captured inside the condition AND the true branch.
        KekropExpression ternary =
                new ConditionalExpressionBuilder()
                        .withCondition(greaterThanZero(capturedLocal))
                        .withTrueExpression(localRead(capturedLocal))
                        .withFalseExpression(intLiteral(-1))
                        .build();

        return new KekropPlainMethodBuilder(FACTORY_METHOD, complexReturn(supertypeQName))
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(defineLocal)
                .withStatement(returnOf(creationOf(supertypeQName, anonBody(returnOf(ternary)))))
                .build();
    }

    /**
     * Builds {@code public static <supertype> make() { int x = localValue; return new <supertype>(){ int
     * produce(){ if (x > 0) { return x; } return -1; } }; }} — the capture of {@code x} sits inside an
     * {@link org.kekrop.model.ast.statement.if_.IfStatement} branch (a nested block), not a flat return. With a
     * positive {@code localValue} the then-branch returns {@code x}, so the oracle observes {@code localValue}.
     */
    @NotNull
    static KekropPlainMethod ifStatementCaptureFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int localValue) {
        KekropLocalVariable capturedLocal = intLocal(CAPTURED_LOCAL_NAME);
        VariableDefinitionStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(capturedLocal)
                        .withInitializer(intLiteral(localValue))
                        .build();

        // if (x > 0) { return x; }  — x captured in the condition and inside the then-block.
        KekropStatement ifCapture =
                new IfStatementBuilder()
                        .withCondition(greaterThanZero(capturedLocal))
                        .withThenStatement(
                                new BlockStatementBuilder()
                                        .withStatement(returnOf(localRead(capturedLocal)))
                                        .build())
                        .build();

        // produce(){ if (x > 0) { return x; } return -1; }
        KekropClass<?> body = anonBody(ifCapture, returnOf(intLiteral(-1)));

        return new KekropPlainMethodBuilder(FACTORY_METHOD, complexReturn(supertypeQName))
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(defineLocal)
                .withStatement(returnOf(creationOf(supertypeQName, body)))
                .build();
    }

    // --- Small shared builders
    // -----------------------------------------------------------------------

    /**
     * A no-argument, no-local {@code public static <supertype> make() { return new <supertype>(){ ... }; }}
     * factory over the supplied anonymous body — used by the enclosing-instance fixtures whose bodies never
     * reference an enclosing local or parameter.
     */
    @NotNull
    private static KekropPlainMethod noArgFactory(
            @NotNull KekropClass<?> outerSnapshot,
            @NotNull String supertypeQName,
            @NotNull KekropClass<?> body) {
        return new KekropPlainMethodBuilder(FACTORY_METHOD, complexReturn(supertypeQName))
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(returnOf(creationOf(supertypeQName, body)))
                .build();
    }

    /**
     * Builds the anonymous body class {@code <supertype>(){ int produce(){ <produceStatements> } }} as a plain
     * class carrying a single {@code produce()} method with the supplied statements.
     */
    @NotNull
    private static KekropClass<?> anonBody(@NotNull KekropStatement... produceStatements) {
        KekropPlainClassBuilder bodyBuilder =
                new KekropPlainClassBuilder()
                        .withQName(BODY_PLACEHOLDER_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC);
        KekropPlainMethodBuilder produce =
                new KekropPlainMethodBuilder(BODY_METHOD, intReturn())
                        .withOwnClass(bodyBuilder.build())
                        .withAccessLevel(AccessLevel.PUBLIC);
        for (KekropStatement statement : produceStatements) {
            produce.withStatement(statement);
        }
        return bodyBuilder.withMethod(produce.build()).build();
    }

    /** A {@code new <supertype>(){ body }} creation carrying no constructor arguments. */
    @NotNull
    private static KekropExpression creationOf(
            @NotNull String supertypeQName, @NotNull KekropClass<?> body) {
        return new NewExpressionBuilder()
                .withType(new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                .withBody(body)
                .build();
    }

    /** {@code local > 0} — a capture-carrying boolean condition over the enclosing local. */
    @NotNull
    private static KekropExpression greaterThanZero(@NotNull KekropLocalVariable local) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(localRead(local))
                .withOperator(BinaryOperator.GREATER)
                .withRight(intLiteral(0))
                .build();
    }

    @NotNull
    private static KekropStatement returnOf(@NotNull KekropExpression expression) {
        return new ReturnStatementBuilder().withExpression(expression).build();
    }

    @NotNull
    private static KekropExpression localRead(@NotNull KekropLocalVariable local) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();
    }

    @NotNull
    private static KekropLocalVariable intLocal(@NotNull String name) {
        return new KekropLocalVariableBuilder(
                        name, new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                .build();
    }

    @NotNull
    private static KekropMethodParameter intParameter(@NotNull String name) {
        return new KekropMethodParameterBuilder(
                        name, new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                .build();
    }

    @NotNull
    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    @NotNull
    private static KekropReturnType intReturn() {
        return new KekropReturnTypeBuilder(
                        new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                .build();
    }

    @NotNull
    private static KekropReturnType complexReturn(@NotNull String qName) {
        return new KekropReturnTypeBuilder(new KekropComplexTypeBuilder().withQName(qName).build())
                .build();
    }
}

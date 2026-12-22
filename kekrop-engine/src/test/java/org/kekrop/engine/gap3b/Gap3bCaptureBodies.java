package org.kekrop.engine.gap3b;

import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpressionBuilder;
import org.kekrop.model.ast.expression.assignment.AssignmentExpressionBuilder;
import org.kekrop.model.ast.expression.assignment.AssignmentOperator;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.expression.operator.UnaryOperator;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpressionBuilder;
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
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Shared model-AST builder for the <b>capturing</b> anonymous-class desugar fixtures. It produces {@code make()} factory methods whose handler-generated body creates
 * an anonymous class whose {@code produce()} <b>captures enclosing state</b> — either an enclosing local
 * variable or an enclosing method parameter — so it is exactly the shape the capture desugar must handle by synthesizing
 * captured {@code val$*} fields plus a synthetic constructor and rewriting the captured references to field
 * accesses.
 * <p>
 * Where {@code gap3a.AnonDesugarBodies} models only <b>non-capturing</b> bodies (a bare constant return), the
 * builders here return the captured value itself, so the reload oracle observes it end-to-end: the desugared
 * satellite must carry the captured value (passed at the {@code new Outer$anonN(captured)} site) and yield it
 * from the hoisted SAM.
 * <p>
 * As in the fixtures the anonymous body is modeled under a <b>neutral placeholder qName</b>: the
 * handler cannot know the synthetic nested name ({@code Outer$anonN}) — the engine owns that naming — so
 * it hands over only the body's members and lets the desugar synthesize and re-own the satellite. The
 * {@code new} node carries <b>no constructor arguments</b>: the captures are the engine's synthesized
 * constructor arguments, not user super-arguments.
 */
final class Gap3bCaptureBodies {

    /** The neutral placeholder qName for the anonymous body; the engine must synthesize {@code Outer$anonN}. */
    @NotNull
    static final String BODY_PLACEHOLDER_QNAME = "org.kekrop.engine.gap3b.AnonymousBodyPlaceholder";

    /** The name of the factory method built on the outer class; the oracle invokes it as the call site. */
    @NotNull static final String FACTORY_METHOD = "make";

    /** The name of the single abstract method the hoisted body implements; the oracle invokes it. */
    @NotNull static final String BODY_METHOD = "produce";

    /** The name of the captured enclosing local variable ({@code int x}) in the local-capture factory. */
    @NotNull static final String CAPTURED_LOCAL_NAME = "x";

    /** The name of the captured enclosing parameter ({@code int p}) in the parameter-capture factory. */
    @NotNull static final String CAPTURED_PARAMETER_NAME = "p";

    private Gap3bCaptureBodies() {}

    /**
     * Builds {@code public static <supertype> make() { int x = value; return new <supertype>(){ int produce(){
     * return x; } }; }} owned (name-wise) by {@code outerSnapshot}.
     * <p>
     * The anonymous body's {@code produce()} reads {@code x}, an enclosing local declared in {@code make()}
     * but neither a field of the body nor a parameter/local of {@code produce()} — a genuine capture. The capture desugar
     * must synthesize a {@code val$x} field + a {@code (int)} constructor, rewrite {@code return x} to
     * {@code return this.val$x}, and pass the local at {@code new Outer$anonN(x)}. The reload oracle then
     * observes {@code produce() == value}.
     *
     * @param outerSnapshot  a snapshot of the outer class being created (supplies the owner name)
     * @param supertypeQName the anonymous class's declared supertype {@code T} (interface or class)
     * @param value          the constant assigned to the captured local {@code x}
     */
    @NotNull
    static KekropPlainMethod capturingEnclosingLocalFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int value) {
        // `int x = value;` — the captured enclosing local, declared in make().
        KekropLocalVariable capturedLocal =
                new KekropLocalVariableBuilder(
                                CAPTURED_LOCAL_NAME,
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();
        VariableDefinitionStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(capturedLocal)
                        .withInitializer(new IntLiteralExpressionBuilder().withValue(value).build())
                        .build();

        // `new <supertype>(){ int produce(){ return x; } }` — produce() captures the enclosing `x`.
        KekropExpression capturedRead =
                new LocalVariableReferenceExpressionBuilder()
                        .withLocalVariable(capturedLocal)
                        .build();
        KekropExpression creation = anonBodyReturning(supertypeQName, capturedRead);

        return new KekropPlainMethodBuilder(FACTORY_METHOD, complexReturn(supertypeQName))
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(defineLocal)
                .withStatement(new ReturnStatementBuilder().withExpression(creation).build())
                .build();
    }

    /**
     * Builds {@code public static <supertype> make(int p) { return new <supertype>(){ int produce(){ return p;
     * } }; }} owned (name-wise) by {@code outerSnapshot}.
     * <p>
     * The anonymous body's {@code produce()} reads {@code p}, an enclosing <b>parameter</b> of {@code make()}
     * but neither a field of the body nor a parameter/local of {@code produce()} — a genuine capture. The capture desugar
     * must synthesize a {@code val$p} field + a {@code (int)} constructor, rewrite {@code return p} to
     * {@code return this.val$p}, and pass the parameter at {@code new Outer$anonN(p)}. The reload oracle
     * invokes {@code make(int)} with an argument and observes {@code produce()} yield exactly that argument.
     *
     * @param outerSnapshot  a snapshot of the outer class being created (supplies the owner name)
     * @param supertypeQName the anonymous class's declared supertype {@code T} (interface or class)
     */
    @NotNull
    static KekropPlainMethod capturingEnclosingParameterFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName) {
        // `int p` — the captured enclosing parameter of make().
        KekropMethodParameter capturedParameter =
                new KekropMethodParameterBuilder(
                                CAPTURED_PARAMETER_NAME,
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();

        // `new <supertype>(){ int produce(){ return p; } }` — produce() captures the enclosing `p`.
        KekropExpression capturedRead =
                new MethodParameterReferenceExpressionBuilder()
                        .withMethodParameter(capturedParameter)
                        .build();
        KekropExpression creation = anonBodyReturning(supertypeQName, capturedRead);

        return new KekropPlainMethodBuilder(FACTORY_METHOD, complexReturn(supertypeQName))
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withParameter(capturedParameter)
                .withStatement(new ReturnStatementBuilder().withExpression(creation).build())
                .build();
    }

    /**
     * Builds {@code public static <supertype> make() { int x = value; return new <supertype>(){ int produce(){
     * x = value; return x; } }; }} owned (name-wise) by {@code outerSnapshot}.
     * <p>
     * The anonymous body <b>writes</b> to the captured enclosing local {@code x} (an assignment whose target is
     * the captured variable). A captured value is effectively final — the capture desugar carries it in a {@code private
     * final val$x} field set only in the synthetic constructor — so rewriting this write would emit a
     * {@code putfield} on a final field outside {@code <init>}, a non-loadable class that
     * {@code ClassFile.verify} would <b>not</b> catch. The engine must instead reject it fast
     * with a located {@code EngineException} naming {@code x}; the reload oracle never runs.
     *
     * @param outerSnapshot  a snapshot of the outer class being created (supplies the owner name)
     * @param supertypeQName the anonymous class's declared supertype {@code T}
     * @param value          the constant assigned to the captured local {@code x}
     */
    @NotNull
    static KekropPlainMethod capturingBodyWritingToEnclosingLocal(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int value) {
        return capturingBodyWithWrite(
                outerSnapshot,
                supertypeQName,
                value,
                capturedLocal ->
                        new VariableAssignmentStatementBuilder()
                                .withTarget(
                                        new LocalVariableReferenceExpressionBuilder()
                                                .withLocalVariable(capturedLocal)
                                                .build())
                                .withValue(
                                        new IntLiteralExpressionBuilder().withValue(value).build())
                                .build());
    }

    /**
     * As {@link #capturingBodyWritingToEnclosingLocal}, but the illegal write is a compound assignment
     * expression {@code x += value;} (an {@code AssignmentExpression}, not a plain assignment statement).
     */
    @NotNull
    static KekropPlainMethod capturingBodyCompoundAssigningEnclosingLocal(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int value) {
        return capturingBodyWithWrite(
                outerSnapshot,
                supertypeQName,
                value,
                capturedLocal ->
                        new AssignmentExpressionBuilder()
                                .withLeftHandSide(
                                        new LocalVariableReferenceExpressionBuilder()
                                                .withLocalVariable(capturedLocal)
                                                .build())
                                .withOperator(AssignmentOperator.PLUS_ASSIGN)
                                .withExpression(
                                        new IntLiteralExpressionBuilder().withValue(value).build())
                                .build());
    }

    /** As {@link #capturingBodyWritingToEnclosingLocal}, but the illegal write is an increment {@code x++;}. */
    @NotNull
    static KekropPlainMethod capturingBodyIncrementingEnclosingLocal(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int value) {
        return capturingBodyWithWrite(
                outerSnapshot,
                supertypeQName,
                value,
                capturedLocal ->
                        new UnaryOperationExpressionBuilder()
                                .withExpression(
                                        new LocalVariableReferenceExpressionBuilder()
                                                .withLocalVariable(capturedLocal)
                                                .build())
                                .withOperator(UnaryOperator.INCREMENT)
                                .withPrefix(false)
                                .build());
    }

    /**
     * Builds {@code public static <supertype> make() { int[] a = new int[1]; return new <supertype>(){ int
     * produce(){ a[0] = value; return a[0]; } }; }}: the body writes an <b>element</b> of the captured array
     * {@code a}, which only reads the captured reference and so stays supported (unlike a write to {@code a}
     * itself).
     */
    @NotNull
    static KekropPlainMethod capturingBodyWritingToCapturedArrayElement(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int value) {
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
        KekropLocalVariable capturedArray =
                new KekropLocalVariableBuilder(
                                CAPTURED_LOCAL_NAME,
                                new KekropArrayTypeBuilder().withType(intType).build())
                        .build();
        VariableDefinitionStatement defineArray =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(capturedArray)
                        .withInitializer(
                                new NewArrayExpressionBuilder()
                                        .withType(intType)
                                        .withDimension(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(1)
                                                        .build())
                                        .build())
                        .build();

        KekropReturnType intReturn = new KekropReturnTypeBuilder(intType).build();
        KekropPlainClassBuilder bodyBuilder =
                new KekropPlainClassBuilder()
                        .withQName(BODY_PLACEHOLDER_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC);
        KekropPlainMethod produce =
                new KekropPlainMethodBuilder(BODY_METHOD, intReturn)
                        .withOwnClass(bodyBuilder.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(elementZeroOf(capturedArray))
                                        .withValue(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(value)
                                                        .build())
                                        .build())
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(elementZeroOf(capturedArray))
                                        .build())
                        .build();
        KekropExpression creation =
                new NewExpressionBuilder()
                        .withType(new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .withBody(bodyBuilder.withMethod(produce).build())
                        .build();

        return new KekropPlainMethodBuilder(FACTORY_METHOD, complexReturn(supertypeQName))
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(defineArray)
                .withStatement(new ReturnStatementBuilder().withExpression(creation).build())
                .build();
    }

    /** The expression {@code array[0]} over a local array variable. */
    @NotNull
    private static KekropExpression elementZeroOf(@NotNull KekropLocalVariable array) {
        return new ArrayAccessExpressionBuilder()
                .withTarget(
                        new LocalVariableReferenceExpressionBuilder()
                                .withLocalVariable(array)
                                .build())
                .withIndex(new IntLiteralExpressionBuilder().withValue(0).build())
                .build();
    }

    @NotNull
    private static KekropPlainMethod capturingBodyWithWrite(
            @NotNull KekropClass<?> outerSnapshot,
            @NotNull String supertypeQName,
            int value,
            @NotNull Function<KekropLocalVariable, KekropStatement> writeToCapturedLocal) {
        // `int x = value;` — the captured enclosing local, declared in make().
        KekropLocalVariable capturedLocal =
                new KekropLocalVariableBuilder(
                                CAPTURED_LOCAL_NAME,
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();
        VariableDefinitionStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(capturedLocal)
                        .withInitializer(new IntLiteralExpressionBuilder().withValue(value).build())
                        .build();

        KekropReturnType intReturn =
                new KekropReturnTypeBuilder(
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();

        // produce(): `x = value; return x;` — the assignment target is the captured local (an
        // illegal write).
        KekropPlainClassBuilder bodyBuilder =
                new KekropPlainClassBuilder()
                        .withQName(BODY_PLACEHOLDER_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC);
        KekropPlainMethod produce =
                new KekropPlainMethodBuilder(BODY_METHOD, intReturn)
                        .withOwnClass(bodyBuilder.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(writeToCapturedLocal.apply(capturedLocal))
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new LocalVariableReferenceExpressionBuilder()
                                                        .withLocalVariable(capturedLocal)
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass body = bodyBuilder.withMethod(produce).build();
        KekropExpression creation =
                new NewExpressionBuilder()
                        .withType(new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .withBody(body)
                        .build();

        return new KekropPlainMethodBuilder(FACTORY_METHOD, complexReturn(supertypeQName))
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(defineLocal)
                .withStatement(new ReturnStatementBuilder().withExpression(creation).build())
                .build();
    }

    /**
     * Builds the anonymous creation {@code new <supertypeQName>(){ int produce(){ return <captured>; } }} as a
     * {@link org.kekrop.model.ast.expression.new_.NewExpression} with a body, where {@code captured} is the
     * (capturing) expression the SAM returns. The {@code new} carries no constructor arguments — the captures
     * are the engine's synthesized constructor arguments, not user super-arguments.
     */
    @NotNull
    private static KekropExpression anonBodyReturning(
            @NotNull String supertypeQName, @NotNull KekropExpression captured) {
        KekropReturnType intReturn =
                new KekropReturnTypeBuilder(
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();

        KekropPlainClassBuilder bodyBuilder =
                new KekropPlainClassBuilder()
                        .withQName(BODY_PLACEHOLDER_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC);
        KekropPlainMethod produce =
                new KekropPlainMethodBuilder(BODY_METHOD, intReturn)
                        .withOwnClass(bodyBuilder.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(captured).build())
                        .build();
        KekropPlainClass body = bodyBuilder.withMethod(produce).build();

        return new NewExpressionBuilder()
                .withType(new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                .withBody(body)
                .build();
    }

    /** A {@link KekropReturnType} over the complex type {@code qName} (the factory's {@code <supertype>} return). */
    @NotNull
    private static KekropReturnType complexReturn(@NotNull String qName) {
        return new KekropReturnTypeBuilder(new KekropComplexTypeBuilder().withQName(qName).build())
                .build();
    }
}

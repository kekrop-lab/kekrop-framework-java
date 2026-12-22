package org.kekrop.engine.gap3a;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpression;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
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
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Shared model-AST builder for the non-capturing anonymous-class desugar fixtures: it produces a
 * {@code public static <T> make() { return new <T>(){ int produce(){ return <value>; } }; }} method
 * entirely as model AST, where {@code <T>} is a supertype resolvable via the Class-File API on the build classpath.
 * <p>
 * The generated body creates a <b>non-capturing</b> anonymous class — its {@code produce()} body references
 * nothing from the enclosing scope (no local, parameter, or {@code this}), it just returns a constant — so
 * it is exactly the shape the non-capturing desugar must hoist into a named nested satellite class. The {@code new} node
 * carries <b>no arguments</b>, so the synthetic satellite's constructor is a plain no-arg
 * {@code super(...)}.
 * <p>
 * The anonymous body is modeled under a <b>neutral placeholder qName</b>: the handler cannot know the
 * synthetic nested name ({@code Outer$anonN}) — the engine owns that naming scheme — so it hands over
 * only the body's members and lets the desugar synthesize and re-own the satellite.
 */
final class AnonDesugarBodies {

    /** The neutral placeholder qName for the anonymous body; the engine must synthesize {@code Outer$anonN}. */
    @NotNull
    static final String BODY_PLACEHOLDER_QNAME = "org.kekrop.engine.gap3a.AnonymousBodyPlaceholder";

    /** The name of the factory method built on the outer class; the oracle invokes it as the call site. */
    @NotNull static final String FACTORY_METHOD = "make";

    /** The name of the single abstract method the hoisted body implements; the oracle invokes it. */
    @NotNull static final String BODY_METHOD = "produce";

    /** The name of the static identity helper the method-argument-position factory routes the anon through. */
    @NotNull static final String IDENTITY_METHOD = "identity";

    private AnonDesugarBodies() {}

    /**
     * Builds the shared non-capturing anonymous creation {@code new <supertypeQName>(){ int <samName>(){
     * return value; } }} as a {@link NewExpression} with a body. The single abstract method is named
     * {@code samName} so a JDK supertype whose SAM is not {@code produce} (e.g. {@code IntSupplier.getAsInt})
     * can be modeled with the exact method it must override. The body references nothing from the enclosing
     * scope (a bare {@code int} literal return), so hoisting it verbatim is capture-free, and the {@code new}
     * carries no arguments (a no-arg synthetic {@code super(...)}).
     */
    @NotNull
    private static KekropExpression anonCreation(
            @NotNull String supertypeQName, int value, @NotNull String samName) {
        KekropReturnType intReturn =
                new KekropReturnTypeBuilder(
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();

        KekropPlainClassBuilder bodyBuilder =
                new KekropPlainClassBuilder()
                        .withQName(BODY_PLACEHOLDER_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC);
        KekropPlainMethod sam =
                new KekropPlainMethodBuilder(samName, intReturn)
                        .withOwnClass(bodyBuilder.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(value)
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass body = bodyBuilder.withMethod(sam).build();

        return new NewExpressionBuilder()
                .withType(new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                .withBody(body)
                .build();
    }

    /**
     * Builds {@code public static <supertype> make() { return new <supertype>(){ int produce(){ return
     * value; } }; }} owned (name-wise) by {@code outerSnapshot}.
     *
     * @param outerSnapshot a snapshot of the outer class being created (supplies the owner name to the body
     *                      back-end, the same idiom the new-class handler uses)
     * @param supertypeQName the anonymous class's declared supertype {@code T} (interface or class)
     * @param value          the constant the hoisted body returns
     */
    @NotNull
    static KekropPlainMethod anonProducerFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int value) {
        KekropReturnType intReturn =
                new KekropReturnTypeBuilder(
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();

        // The anonymous body as model AST: a plain class carrying `public int produce(){ return
        // value; }`.
        // It references nothing from the enclosing scope, so hoisting it verbatim is capture-free.
        KekropPlainClassBuilder bodyBuilder =
                new KekropPlainClassBuilder()
                        .withQName(BODY_PLACEHOLDER_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC);
        KekropPlainMethod produce =
                new KekropPlainMethodBuilder(BODY_METHOD, intReturn)
                        .withOwnClass(bodyBuilder.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(value)
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass body = bodyBuilder.withMethod(produce).build();

        // `new <supertype>(){ body }` — no constructor arguments => non-capturing, no-arg
        // super-constructor.
        KekropExpression creation =
                new NewExpressionBuilder()
                        .withType(new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .withBody(body)
                        .build();

        // `public static <supertype> make() { return new <supertype>(){...}; }`
        return new KekropPlainMethodBuilder(
                        FACTORY_METHOD,
                        new KekropReturnTypeBuilder(
                                        new KekropComplexTypeBuilder()
                                                .withQName(supertypeQName)
                                                .build())
                                .build())
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(new ReturnStatementBuilder().withExpression(creation).build())
                .build();
    }

    /**
     * As {@link #anonProducerFactory(KekropClass, String, int)}, but the hoisted single abstract method is
     * named {@code samName} instead of {@code produce}. Used for a JDK supertype whose SAM has a different
     * name (e.g. {@code java.util.function.IntSupplier.getAsInt}).
     */
    @NotNull
    static KekropPlainMethod anonProducerFactory(
            @NotNull KekropClass<?> outerSnapshot,
            @NotNull String supertypeQName,
            int value,
            @NotNull String samName) {
        return new KekropPlainMethodBuilder(
                        FACTORY_METHOD,
                        new KekropReturnTypeBuilder(
                                        new KekropComplexTypeBuilder()
                                                .withQName(supertypeQName)
                                                .build())
                                .build())
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(anonCreation(supertypeQName, value, samName))
                                .build())
                .build();
    }

    /**
     * Builds {@code public static <supertype> make() { <supertype> local = new <supertype>(){ int produce(){
     * return value; } }; return local; }} — the anonymous creation sits in a <b>local-variable
     * initializer</b>, not a {@code return}. This pins the desugar's {@code (T) new Outer$anonN()} CHECKCAST
     * device in a {@link VariableDefinitionStatement} position (the initializer is rewritten, the local is
     * then returned unchanged).
     */
    @NotNull
    static KekropPlainMethod anonInLocalVariableFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int value) {
        KekropReturnType supertypeReturn =
                new KekropReturnTypeBuilder(
                                new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .build();

        // `<supertype> local = new <supertype>(){...};`
        KekropLocalVariable local =
                new KekropLocalVariableBuilder(
                                "local",
                                new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .build();
        VariableDefinitionStatement define =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(local)
                        .withInitializer(anonCreation(supertypeQName, value, BODY_METHOD))
                        .build();

        // `return local;`
        KekropExpression localRead =
                new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();

        return new KekropPlainMethodBuilder(FACTORY_METHOD, supertypeReturn)
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(define)
                .withStatement(new ReturnStatementBuilder().withExpression(localRead).build())
                .build();
    }

    /**
     * Builds {@code public static <supertype> identity(<supertype> p) { return p; }} — the static helper the
     * method-argument-position factory routes the anonymous creation through, so the desugar must rewrite an
     * anon in a {@link org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression} argument
     * position. Returns the parameter unchanged, so the call site's result is exactly the hoisted satellite.
     */
    @NotNull
    static KekropPlainMethod identityFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName) {
        KekropReturnType supertypeReturn =
                new KekropReturnTypeBuilder(
                                new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .build();
        KekropMethodParameter parameter =
                new KekropMethodParameterBuilder(
                                "p",
                                new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .build();

        return new KekropPlainMethodBuilder(IDENTITY_METHOD, supertypeReturn)
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withParameter(parameter)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new MethodParameterReferenceExpressionBuilder()
                                                .withMethodParameter(parameter)
                                                .build())
                                .build())
                .build();
    }

    /**
     * Builds {@code public static <supertype> make() { return identity(new <supertype>(){ int produce(){
     * return value; } }); }} — the anonymous creation sits in a <b>method-call argument</b> position (the sole
     * argument to {@code identity}), not a {@code return} value directly. This pins the desugar's
     * {@code (T) new Outer$anonN()} CHECKCAST device inside a {@code MethodInvocationExpression} argument (the
     * argument is rewritten in place, the invocation is otherwise preserved).
     *
     * @param identity the {@link #identityFactory} method this call targets (its owner supplies the invokestatic descriptor)
     */
    @NotNull
    static KekropPlainMethod anonAsMethodArgumentFactory(
            @NotNull KekropClass<?> outerSnapshot,
            @NotNull String supertypeQName,
            int value,
            @NotNull KekropPlainMethod identity) {
        KekropReturnType supertypeReturn =
                new KekropReturnTypeBuilder(
                                new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .build();

        // `identity(new <supertype>(){...})` — a static internal call whose sole argument is the
        // anon.
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withMethod(identity)
                        .withArgument(anonCreation(supertypeQName, value, BODY_METHOD))
                        .build();

        return new KekropPlainMethodBuilder(FACTORY_METHOD, supertypeReturn)
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(new ReturnStatementBuilder().withExpression(call).build())
                .build();
    }

    /**
     * Builds {@code public static <supertype> make() { int enclosingLocal = value; return new <supertype>(){
     * int produce(){ return enclosingLocal + 1; } }; }} owned (name-wise) by {@code outerSnapshot}.
     * <p>
     * The anonymous body <b>captures</b> the enclosing local {@code enclosingLocal} — neither a parameter nor a
     * local of {@code produce()} — with the capturing reference <b>buried inside a
     * {@code BinaryOperationExpression}</b> ({@code enclosingLocal + 1}). the capture desugar handles exactly
     * this: it synthesizes a {@code val$enclosingLocal} field + a synthetic constructor, rewrites the nested
     * {@code enclosingLocal} to {@code this.val$enclosingLocal} (the binary operation rebuilt bottom-up), and
     * passes the local at {@code new Outer$anonN(enclosingLocal)}. The reload oracle then observes
     * {@code produce() == value + 1} — the capture flowed through and the surrounding arithmetic executed.
     *
     * @param outerSnapshot  a snapshot of the outer class being created (supplies the owner name)
     * @param supertypeQName the anonymous class's declared supertype {@code T}
     * @param value          the constant assigned to the captured local {@code enclosingLocal}
     */
    @NotNull
    static KekropPlainMethod capturingProducerFactory(
            @NotNull KekropClass<?> outerSnapshot, @NotNull String supertypeQName, int value) {
        KekropReturnType intReturn =
                new KekropReturnTypeBuilder(
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();

        // `int enclosingLocal = value;` — the captured enclosing local, declared in make() but read
        // only from
        // produce(): a genuine free variable of the anonymous body.
        KekropLocalVariable enclosingLocal =
                new KekropLocalVariableBuilder(
                                "enclosingLocal",
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build())
                        .build();
        VariableDefinitionStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(enclosingLocal)
                        .withInitializer(new IntLiteralExpressionBuilder().withValue(value).build())
                        .build();

        // The capturing reference is buried inside `enclosingLocal + 1`: the capture rewrite must
        // reach it and
        // rebuild the binary operation bottom-up, substituting the read with
        // `this.val$enclosingLocal`.
        KekropExpression capturingBinary =
                new BinaryOperationExpressionBuilder()
                        .withLeft(
                                new LocalVariableReferenceExpressionBuilder()
                                        .withLocalVariable(enclosingLocal)
                                        .build())
                        .withOperator(BinaryOperator.PLUS)
                        .withRight(new IntLiteralExpressionBuilder().withValue(1).build())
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
                                new ReturnStatementBuilder()
                                        .withExpression(capturingBinary)
                                        .build())
                        .build();
        KekropPlainClass body = bodyBuilder.withMethod(produce).build();

        KekropExpression creation =
                new NewExpressionBuilder()
                        .withType(new KekropComplexTypeBuilder().withQName(supertypeQName).build())
                        .withBody(body)
                        .build();

        return new KekropPlainMethodBuilder(
                        FACTORY_METHOD,
                        new KekropReturnTypeBuilder(
                                        new KekropComplexTypeBuilder()
                                                .withQName(supertypeQName)
                                                .build())
                                .build())
                .withOwnClass(outerSnapshot)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(defineLocal)
                .withStatement(new ReturnStatementBuilder().withExpression(creation).build())
                .build();
    }
}

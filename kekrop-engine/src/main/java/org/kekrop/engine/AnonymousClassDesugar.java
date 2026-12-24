package org.kekrop.engine;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpressionBuilder;
import org.kekrop.model.ast.expression.assignment.AssignmentExpression;
import org.kekrop.model.ast.expression.assignment.AssignmentExpressionBuilder;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.cast.CastExpression;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.conditional.ConditionalExpression;
import org.kekrop.model.ast.expression.conditional.ConditionalExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.instanceof_.InstanceOfExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpression;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpression;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpression;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpression;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpression;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpression;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpression;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpression;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpression;
import org.kekrop.model.ast.expression.operator.UnaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReference;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpression;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.assert_.AssertStatement;
import org.kekrop.model.ast.statement.block.BlockStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.break_.BreakStatement;
import org.kekrop.model.ast.statement.continue_.ContinueStatement;
import org.kekrop.model.ast.statement.do_.DoWhileStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatement;
import org.kekrop.model.ast.statement.enhancedfor.EnhancedForStatement;
import org.kekrop.model.ast.statement.for_.ForStatement;
import org.kekrop.model.ast.statement.if_.IfStatement;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.labeled.LabeledStatement;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.switch_.SwitchStatement;
import org.kekrop.model.ast.statement.synchronized_.SynchronizedStatement;
import org.kekrop.model.ast.statement.throw_.ThrowStatement;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.try_.CatchClause;
import org.kekrop.model.ast.statement.try_.TryStatement;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatement;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatement;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.declaration.VariableDeclarationStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.statement.while_.WhileStatement;
import org.kekrop.model.ast.statement.yield_.YieldStatement;
import org.kekrop.model.ast.statement.yield_.YieldStatementBuilder;
import org.kekrop.model.ast.switch_.SwitchCase;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * The <b>anonymous-class desugar</b> pass. It
 * runs once per {@link KekropEngine#run(EngineInput)}, <b>after</b> every handler has finished but
 * <b>before</b> the {@code kekrop-bytecode} write, and rewrites every generated {@code new T(args){body}}
 * ({@link NewExpression#getBody()} {@code != null}) it finds in a changed class's generated method bodies
 * into a named nested satellite class plus a {@code new Outer$anonN(args)} call at the original site.
 * <p>
 * The framework does not emit a bytecode-anonymous {@code Outer$1}; a behaviourally identical <b>named</b>
 * nested class is simpler and reuses the existing engine machinery (design of record):
 * <ul>
 * <li><b>Kind resolution via the Class-File API, never classloading (ENGINE-DESUGAR-4).</b> The kind of {@code T} is read
 * off the build classpath through {@link #classLoader}
 * ({@code getResourceAsStream(internalName + ".class")} → {@link BytecodeMapper#read(byte[])}), the
 * same no-classload pattern as {@link ClasspathExternalCallResolver} and
 * {@link ClassWorld#loadNeighbor}; an unresolvable / malformed {@code T} is a located
 * {@link EngineException}.</li>
 * <li><b>Verbatim hoist (ENGINE-DESUGAR-4).</b> The anonymous body's members are moved into the satellite; the
 * owning-class back-reference is repointed to it, and only a capturing body has its method bodies rewritten
 * (ENGINE-DESUGAR-6).</li>
 * <li><b>Generics survive (ENGINE-DESUGAR-5).</b> The satellite takes {@code T} with its type arguments and
 * declares the enclosing type variables that it names ({@link EnclosingTypeVariables}).</li>
 * <li><b>Reuses the new-class write-back.</b> The satellite is registered through {@link Context#createClass(String)}:
 * born-changed, no original bytes, its generated body lowered by {@code write}. The satellite declares
 * {@code Outer} as its declaring class and {@code Outer} lists it as nested, so it becomes a member class of
 * {@code Outer} and joins its nest ({@link NestCompletion}, ENGINE-CREATION-3).</li>
 * </ul>
 * <p>
 * <b>Boundaries (fail-fast, this slice).</b> A body may capture an enclosing local or parameter
 * (ENGINE-DESUGAR-6) but not write to it (ENGINE-DESUGAR-9). A body that reaches the enclosing instance
 * ({@code this}, an instance field or method) is rejected with a clear message (ENGINE-DESUGAR-7); the
 * capture analysis is <b>sound and fail-closed</b> — see {@link CaptureAnalysis} — so an unprovable body is
 * rejected rather than hoisted blind. Constructor arguments to the hoisted class ({@code super(args)}) are
 * likewise rejected — the {@code kekrop-bytecode} write side lowers only a no-argument {@code super()} — and a class
 * supertype {@code T} lacking an accessible no-arg constructor is rejected up front (its synthetic
 * {@code super()} would otherwise fail to link at load). A body member field carrying a non-constant
 * initializer is rejected too (the write side emits an initializer only as a {@code static final}
 * {@code ConstantValue}, BYTECODE-FIELDS-2, so a verbatim hoist would silently drop it). Only <b>generated</b> AST
 * is reshaped: a method whose body is a single opaque {@link UnparsedStatement} (a read, existing body —
 * BYTECODE-OPACITY-1) is never inspected or rewritten. Any {@code new}-with-body the mainstream rewriter does not
 * reach survives to the {@code kekrop-bytecode} {@code emitNew} guard, which fails fast — so a missed node is a
 * located build failure, never silent corrupt output.
 */
final class AnonymousClassDesugar {

    private static final String CLASS_RESOURCE_SUFFIX = ".class";

    @NotNull private final ClassLoader classLoader;

    @NotNull private final BytecodeMapper mapper = new BytecodeMapper();

    /**
     * Per-run memo of each supertype {@code T}'s read model ({@code qName → model}), so a given {@code T}'s
     * {@code .class} is resolved and read at most once across the whole pass — its kind (class vs interface)
     * and, for a class, its constructors are both derived from the one read. Mirrors the per-run class memo
     * of {@link ClasspathExternalCallResolver}.
     */
    @NotNull private final Map<String, KekropClass<?>> supertypeModelMemo = new HashMap<>();

    /**
     * Builds a per-run desugar reading supertypes through {@code classLoader} (the run's build classpath).
     *
     * @param classLoader the run's class loader, used to resolve a supertype's own {@code .class} resource
     *                    by {@code getResourceAsStream}; never {@code null}
     * @throws NullPointerException if {@code classLoader} is {@code null}
     */
    AnonymousClassDesugar(@NotNull ClassLoader classLoader) {
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader");
    }

    /**
     * Desugars every generated anonymous-class body in the run's changed classes, mutating
     * {@code world} in place: the enclosing call site is repointed to {@code new Outer$anonN(...)} and each
     * satellite is registered (born-changed) so the write-once-at-end pass emits it.
     * <p>
     * The changed entries are snapshotted first, since synthesizing a satellite registers a new entry into
     * the same world; iterating a snapshot keeps that mutation clear of the walk.
     *
     * @param world the run-scoped world accumulated over the pass, never {@code null}
     */
    void desugar(@NotNull ClassWorld world) {
        Objects.requireNonNull(world, "world");
        // Snapshot: createClass(...) below registers satellite entries into the same map, so the
        // outer walk
        // must iterate a copy rather than the live changed-entries view.
        List<ClassWorld.Entry> outerEntries = new ArrayList<>(world.changedEntries());
        for (ClassWorld.Entry entry : outerEntries) {
            desugarEntry(world, entry);
        }
    }

    /**
     * Desugars one changed entry: only a {@link KekropPlainClass} carries generated method bodies in this
     * slice. Each non-opaque declared method's body is rewritten; a change is applied to the entry's builder
     * (method swap + nested-class wiring) only when the walk actually rewrote something, so an entry with no
     * anonymous body is left byte-for-byte as it was.
     */
    private void desugarEntry(@NotNull ClassWorld world, @NotNull ClassWorld.Entry entry) {
        KekropClass<?> outerModel = entry.currentModel();
        if (!(outerModel instanceof KekropPlainClass outerPlain)) {
            // Interfaces/enums/records do not carry the generated plain-method bodies an
            // anonymous-class
            // factory lives in here; a body that somehow survives elsewhere hits the bytecode
            // emitNew guard.
            return;
        }
        String outerQName = outerPlain.getQName();
        DesugarScope scope = new DesugarScope(world, outerQName);

        // Rewrite each generated method body; collect (old, replacement) pairs. Reading
        // currentModel() is a
        // pure snapshot — the entry's builder is not touched until a real change is applied below.
        List<KekropPlainMethod> originals = new ArrayList<>();
        List<KekropPlainMethod> replacements = new ArrayList<>();
        for (KekropPlainMethod method : outerPlain.getDeclaredMethods()) {
            if (isOpaque(method.getStatementList())) {
                // A read, existing body is a single opaque UnparsedStatement (BYTECODE-OPACITY-1):
                // never inspected.
                continue;
            }
            scope.enclosingVariables = EnclosingTypeVariables.visibleIn(outerPlain, method);
            KekropStatementList rewritten = rewriteBody(method.getStatementList(), scope);
            if (rewritten == null) {
                continue;
            }
            // The copy-builder does not carry name/returnType (they live on the plain-method
            // subclass), so
            // both are re-set explicitly; the body is replaced with the rewritten statement list.
            replacements.add(
                    new KekropPlainMethodBuilder(method)
                            .withName(method.getName())
                            .withReturnType(method.getReturnType())
                            .withBody(rewritten)
                            .build());
            originals.add(method);
        }

        if (replacements.isEmpty()) {
            return;
        }

        // Apply: swap each rewritten method and wire every synthesized satellite as a nested class
        // of the
        // outer, so the outer emits the InnerClasses entry that pairs with the satellite's own
        // (BYTECODE-NESTING-2).
        KekropPlainClassBuilder outerBuilder = (KekropPlainClassBuilder) entry.edit();
        for (int i = 0; i < replacements.size(); i++) {
            outerBuilder.withoutMethod(originals.get(i));
            outerBuilder.withMethod(replacements.get(i));
        }
        for (KekropClass<?> satelliteStub : scope.satelliteStubs) {
            outerBuilder.withNestedClass(satelliteStub);
        }
    }

    // --- Body rewriting
    // -------------------------------------------------------------------------------

    /**
     * Rewrites a method/initializer body's statement list, returning a fresh {@link KekropStatementList} when
     * anything changed or {@code null} when the body is untouched (reference-equality: an unchanged node is
     * returned as-is by the recursive rewriter, so an identical result means nothing was hoisted).
     */
    @Nullable
    private KekropStatementList rewriteBody(
            @NotNull ReadOnlyKekropStatementList body, @NotNull DesugarScope scope) {
        boolean changed = false;
        KekropStatementList out = KekropStatementList.of();
        for (KekropStatement statement : body) {
            KekropStatement rewritten = rewriteStatement(statement, scope);
            if (rewritten != statement) {
                changed = true;
            }
            out.add(rewritten);
        }
        return changed ? out : null;
    }

    /**
     * Rewrites one statement, recursing into the expression positions where a generated anonymous-class
     * creation can appear (a return value, a variable initializer, or a bare expression-statement). A form
     * this mainstream walker does not cover is returned unchanged; any {@code new}-with-body hiding inside it
     * survives to the {@code kekrop-bytecode} {@code emitNew} guard (a located failure, not silent corruption).
     */
    @NotNull
    private KekropStatement rewriteStatement(
            @NotNull KekropStatement statement, @NotNull DesugarScope scope) {
        return switch (statement) {
            case ReturnStatement returnStatement -> {
                KekropExpression value = returnStatement.getExpression();
                KekropExpression rewritten = rewriteExpression(value, scope);
                if (rewritten == value) {
                    yield returnStatement;
                }
                yield new ReturnStatementBuilder().withExpression(rewritten).build();
            }
            case VariableDefinitionStatement definition -> {
                KekropExpression initializer = definition.getInitializer();
                KekropExpression rewritten = rewriteExpression(initializer, scope);
                if (rewritten == initializer) {
                    yield definition;
                }
                yield new VariableDefinitionStatementBuilder()
                        .withLocalVariable(definition.getLocalVariable())
                        .withInitializer(Objects.requireNonNull(rewritten, "rewritten initializer"))
                        .build();
            }
            case KekropExpression expression ->
                    // A bare expression-statement (an expression used as a statement, e.g. a
                    // factory call whose
                    // argument is the anonymous creation): a KekropExpression is itself a
                    // KekropStatement.
                    rewriteExpression(expression, scope);
            default -> statement;
        };
    }

    /**
     * Rewrites one expression. The load-bearing case is a {@link NewExpression} whose {@link NewExpression#getBody()}
     * is non-{@code null}: it is hoisted to a satellite and replaced with {@code new Outer$anonN(args)}. Other
     * compositional forms (a body-less {@code new}'s arguments, an invocation's receiver/arguments, a cast)
     * are recursed into so a nested anonymous creation is still reached; every other form is returned
     * unchanged.
     * <p>
     * {@code null} in, {@code null} out — the method is a pass-through for an absent expression (an omitted
     * receiver or initializer); every other path returns a non-{@code null} rewrite. The {@code @Contract}
     * states that so callers need not re-check what they just passed in non-{@code null}.
     */
    @Nullable
    @Contract("null, _ -> null; !null, _ -> !null")
    private KekropExpression rewriteExpression(
            @Nullable KekropExpression expression, @NotNull DesugarScope scope) {
        if (expression == null) {
            return null;
        }
        return switch (expression) {
            case NewExpression newExpression -> {
                if (newExpression.getBody() != null) {
                    yield hoistAnonymousBody(newExpression, scope);
                }
                yield rewriteNewArguments(newExpression, scope);
            }
            case MethodInvocationExpression invocation ->
                    rewriteMethodInvocation(invocation, scope);
            case CastExpression cast -> {
                KekropExpression inner = cast.getExpression();
                KekropExpression rewritten = rewriteExpression(inner, scope);
                if (rewritten == inner) {
                    yield cast;
                }
                yield new CastExpressionBuilder()
                        .withType(cast.getType())
                        .withExpression(Objects.requireNonNull(rewritten, "rewritten cast operand"))
                        .build();
            }
            default -> expression;
        };
    }

    /** Recurses into a body-less {@code new T(args)}'s arguments, rebuilding only when an argument changed. */
    @NotNull
    private KekropExpression rewriteNewArguments(
            @NotNull NewExpression newExpression, @NotNull DesugarScope scope) {
        List<KekropExpression> rewrittenArgs = new ArrayList<>();
        boolean changed = false;
        for (KekropExpression argument : newExpression.getArguments()) {
            KekropExpression rewritten = rewriteExpression(argument, scope);
            if (rewritten != argument) {
                changed = true;
            }
            rewrittenArgs.add(Objects.requireNonNull(rewritten, "rewritten argument"));
        }
        if (!changed) {
            return newExpression;
        }
        NewExpressionBuilder builder = new NewExpressionBuilder().withType(newExpression.getType());
        for (KekropExpression argument : rewrittenArgs) {
            builder.withArgument(argument);
        }
        return builder.build();
    }

    /** Recurses into an invocation's receiver and arguments, rebuilding only when something changed. */
    @NotNull
    private KekropExpression rewriteMethodInvocation(
            @NotNull MethodInvocationExpression invocation, @NotNull DesugarScope scope) {
        KekropExpression target = invocation.getTarget();
        KekropExpression rewrittenTarget = rewriteExpression(target, scope);
        List<KekropExpression> rewrittenArgs = new ArrayList<>();
        boolean changed = rewrittenTarget != target;
        for (KekropExpression argument : invocation.getArguments()) {
            KekropExpression rewritten = rewriteExpression(argument, scope);
            if (rewritten != argument) {
                changed = true;
            }
            rewrittenArgs.add(Objects.requireNonNull(rewritten, "rewritten argument"));
        }
        if (!changed) {
            return invocation;
        }
        org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder builder =
                new org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder()
                        .withMethod(invocation.getMethod());
        if (rewrittenTarget != null) {
            builder.withTarget(rewrittenTarget);
        }
        for (KekropExpression argument : rewrittenArgs) {
            builder.withArgument(argument);
        }
        return builder.build();
    }

    // --- Satellite synthesis
    // --------------------------------------------------------------------------

    /**
     * Hoists a {@code new T(){body}} into a fresh named nested satellite class and returns the replacement
     * {@code new Outer$anonN(capturedValues...)} creation.
     * <p>
     * <b>Capture.</b> A body that reads an enclosing local variable or method parameter
     * is desugared rather than rejected: a scope-aware free-variable analysis ({@link CaptureAnalysis}) collects
     * the ordered captured references; the satellite gains one {@code private final val$<name>} field per
     * capture plus a synthetic constructor {@code (captures...)} that calls {@code super()} then assigns each
     * field from the matching parameter; and the hoisted body is rewritten ({@link CaptureRewriter}) so each
     * captured reference becomes a read of the matching field on the satellite's own {@code this}. The captured
     * values — the original enclosing references, valid in the enclosing method's scope — are passed at the
     * {@code new} site. A body that captures the enclosing <b>instance</b> ({@code this}/an enclosing field/an
     * instance-method call) remains out of scope (the model cannot denote an enclosing {@code this} distinct
     * from the satellite's own {@code this}) and is still rejected fail-fast by the analysis. A
     * non-capturing body takes the verbatim hoist unchanged.
     * <p>
     * Constructor arguments to the anonymous class itself (a {@code super(args)} call) are still rejected — the
     * {@code kekrop-bytecode} write side lowers only a no-argument {@code super()}.
     */
    @NotNull
    private KekropExpression hoistAnonymousBody(
            @NotNull NewExpression newExpression, @NotNull DesugarScope scope) {
        KekropClass<?> body = Objects.requireNonNull(newExpression.getBody(), "anonymous body");
        String supertypeQName = newExpression.getType().getName();

        if (!newExpression.getArguments().isEmpty()) {
            throw new EngineException(
                    "cannot desugar anonymous class new "
                            + supertypeQName
                            + "(args){...} on "
                            + scope.outerQName
                            + ": constructor arguments to a hoisted anonymous"
                            + " class (a super(args) call) are out of scope — the write side lowers only a"
                            + " no-argument super()");
        }
        if (!(body instanceof KekropPlainClass plainBody)) {
            throw new EngineException(
                    "cannot desugar anonymous class new "
                            + supertypeQName
                            + "(){...} on "
                            + scope.outerQName
                            + ": its body is a "
                            + body.getClass().getSimpleName()
                            + ", not a plain-class body");
        }
        rejectBodyInitializers(plainBody, supertypeQName, scope.outerQName);
        rejectBodyFields(plainBody, supertypeQName, scope.outerQName);

        KekropClass<?> supertypeModel = resolveSupertypeModel(supertypeQName, scope.outerQName);
        boolean supertypeIsInterface = supertypeModel instanceof KekropInterface;
        if (!supertypeIsInterface) {
            // extends T requires an accessible no-arg T.<init>()V for the synthetic super() to
            // link;
            // ClassFile.verify does not resolve cross-class methods, so an absent one would only
            // surface
            // as a NoSuchMethodError at load — fail fast instead.
            verifyAccessibleNoArgConstructor(supertypeModel, supertypeQName, scope.outerQName);
        }

        // The body's own fields are members of the satellite and bound names during the capture
        // analysis.
        Set<String> boundFields = new HashSet<>();
        for (KekropClassField field : plainBody.getFieldMap().values()) {
            boundFields.add(field.getName());
        }

        // Free-variable analysis: collect the ordered captured enclosing locals/parameters
        // (fail-fast on an
        // enclosing-instance capture / an unprovable body — see CaptureAnalysis). An empty map is
        // the
        // non-capturing case.
        CaptureAnalysis analysis = new CaptureAnalysis(supertypeQName, scope.outerQName);
        Map<String, Capture> captures = new LinkedHashMap<>();
        for (KekropPlainMethod method : plainBody.getDeclaredMethods()) {
            analysis.collectMethod(method, boundFields, captures);
        }

        String satelliteQName = scope.outerQName + "$anon" + scope.nextOrdinal();
        KekropClass<?> outerStub = qNameStub(scope.outerQName);
        KekropClass<?> satelliteStub = qNameStub(satelliteQName);

        // Register the satellite (born-changed, no original bytes — the write path) and configure
        // it.
        KekropPlainClassBuilder satellite = scope.world.createClass(satelliteQName);
        satellite.withDeclaringClass(outerStub);
        // With its type arguments, which the write side puts into the satellite's Signature only:
        // the class file's superclass and interface entries stay erased (ENGINE-DESUGAR-5).
        KekropComplexType supertype = newExpression.getType();
        if (supertypeIsInterface) {
            // extends Object implements T: the model carries null for the implicit Object
            // superclass.
            satellite.withInterface(supertype);
        } else {
            // extends T: the no-arg super() below targets T.<init>()V.
            satellite.withSuperClass(supertype);
        }

        // Move the body's own fields verbatim, then add one synthetic capture field per captured
        // value.
        for (KekropClassField field : plainBody.getFieldMap().values()) {
            satellite.withField(field);
        }
        for (Capture capture : captures.values()) {
            satellite.withField(capture.field());
        }

        // Hoist each method; when the body captures, rewrite each captured reference to a read of
        // the matching
        // val$ field on the satellite's own this (a non-capturing body is copied verbatim — the
        // rewriter is a
        // no-op over it).
        CaptureRewriter rewriter =
                new CaptureRewriter(analysis, captures, supertypeQName, scope.outerQName);
        for (KekropPlainMethod method : plainBody.getDeclaredMethods()) {
            KekropPlainMethodBuilder hoisted =
                    new KekropPlainMethodBuilder(method)
                            .withName(method.getName())
                            .withReturnType(method.getReturnType())
                            .withOwnClass(satelliteStub);
            if (!captures.isEmpty()) {
                hoisted.withBody(rewriter.rewriteMethod(method, boundFields));
            }
            satellite.withMethod(hoisted.build());
        }

        // Synthesize the constructor: a bare super() for a non-capturing body, or super() + one
        // field
        // assignment per capture (from the matching synthetic parameter) for a capturing one.
        satellite.withConstructor(syntheticConstructor(satelliteStub, captures.values()));

        EnclosingTypeVariables.declareNamed(satellite, scope.enclosingVariables);

        scope.satelliteStubs.add(satelliteStub);

        // Replace the call site with `(T) new Outer$anonN(capturedValues...)`. The captured value
        // expressions
        // are the ORIGINAL enclosing references, valid in the enclosing method's scope. The upcast
        // to T is
        // redundant at runtime (the satellite is-a T) but load-bearing for verification: it lowers
        // to a
        // CHECKCAST T, pinning the expression's static type to T so an enclosing
        // `ARETURN`/assignment verifies
        // against T WITHOUT the verifier having to load the freshly generated satellite (which is
        // not yet on
        // the classpath when ClassFile.verify runs).
        NewExpressionBuilder creation =
                new NewExpressionBuilder().withType(complexType(satelliteQName));
        for (Capture capture : captures.values()) {
            creation.withArgument(
                    EnclosingTypeVariables.passedAs(
                            capture.valueExpression(),
                            capture.field().getType(),
                            satellite.build().getTypeParameterList()));
        }
        return new CastExpressionBuilder()
                .withType(newExpression.getType())
                .withExpression(creation.build())
                .build();
    }

    /**
     * Synthesizes the satellite's {@code public} constructor. For a non-capturing body it is the bare
     * {@code super()} (Object for an interface supertype, {@code T} for a class supertype — the write side
     * derives the target from the satellite's own superclass). For a capturing body it takes one parameter per
     * capture and its body is {@code super()} followed by {@code this.val$<name> = <param>} for each capture, so
     * the captured values flow into the synthetic fields.
     */
    @NotNull
    private static KekropConstructor syntheticConstructor(
            @NotNull KekropClass<?> satelliteStub, @NotNull Iterable<Capture> captures) {
        KekropConstructorBuilder constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(satelliteStub)
                        .withAccessLevel(AccessLevel.PUBLIC);
        for (Capture capture : captures) {
            constructor.withParameter(capture.parameter());
        }
        // super() must run before any putfield on this (the JVM verifier requires the receiver
        // initialized).
        constructor.withStatement(new SuperConstructorInvocationBuilder().build());
        for (Capture capture : captures) {
            FieldAccessorExpression fieldTarget =
                    new FieldAccessorExpressionBuilder()
                            .withTarget(new ThisExpressionBuilder().build())
                            .withField(capture.field())
                            .build();
            MethodParameterReferenceExpression parameterRead =
                    new MethodParameterReferenceExpressionBuilder()
                            .withMethodParameter(capture.parameter())
                            .build();
            constructor.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(fieldTarget)
                            .withValue(parameterRead)
                            .build());
        }
        return constructor.build();
    }

    /**
     * Fails fast if the anonymous body declares constructors or initializers — dropping them into the
     * verbatim hoist would silently lose behaviour, so it is rejected loudly (out of scope for this slice).
     */
    private void rejectBodyInitializers(
            @NotNull KekropPlainClass body,
            @NotNull String supertypeQName,
            @NotNull String outerQName) {
        if (!body.getConstructorList().isEmpty()
                || !body.getStaticInitializerList().isEmpty()
                || !body.getInstanceInitializerList().isEmpty()) {
            throw new EngineException(
                    "cannot desugar anonymous class new "
                            + supertypeQName
                            + "(){...} on "
                            + outerQName
                            + ": its body declares constructors or initializers, which"
                            + " the verbatim hoist does not carry — out of scope");
        }
    }

    /**
     * Fails fast if the anonymous body declares a member field whose non-constant initializer the verbatim
     * hoist would silently drop. The {@code kekrop-bytecode} write side ({@code FieldEmitter}, BYTECODE-FIELDS-2) emits
     * a field initializer <b>only</b> as a {@code ConstantValue}, and only for a {@code static final}
     * compile-time constant literal; any other initializer (a non-static field, or a computed value) is not
     * emitted at all. Symmetric with {@link #rejectBodyInitializers}: reject it loudly rather than lose
     * behaviour silently. A {@code static final} compile-time constant may remain (BYTECODE-FIELDS-2).
     */
    private void rejectBodyFields(
            @NotNull KekropPlainClass body,
            @NotNull String supertypeQName,
            @NotNull String outerQName) {
        for (KekropClassField field : body.getFieldMap().values()) {
            KekropExpression initializer = field.getInitialValue();
            if (initializer == null || initializer instanceof NullExpression) {
                // No initializer (the builder default) — nothing the write side would drop.
                continue;
            }
            ReadOnlyKekropModifierList modifiers = field.getModifierList();
            boolean staticFinalConstant =
                    modifiers.contains(KekropModifier.STATIC)
                            && modifiers.contains(KekropModifier.FINAL)
                            && isCompileTimeConstant(initializer);
            if (!staticFinalConstant) {
                throw new EngineException(
                        "cannot desugar anonymous class new "
                                + supertypeQName
                                + "(){...} on "
                                + outerQName
                                + ": its body field '"
                                + field.getName()
                                + "' carries a"
                                + " non-constant initializer, which the write side emits only as a static-final"
                                + " ConstantValue (BYTECODE-FIELDS-3) — a verbatim hoist would silently drop it (out of"
                                + " scope)");
            }
        }
    }

    /** Whether an expression is a compile-time constant literal the write side can carry as a ConstantValue. */
    private static boolean isCompileTimeConstant(@NotNull KekropExpression expression) {
        return expression instanceof IntLiteralExpression
                || expression instanceof LongLiteralExpression
                || expression instanceof FloatLiteralExpression
                || expression instanceof DoubleLiteralExpression
                || expression instanceof BooleanLiteralExpression
                || expression instanceof CharLiteralExpression
                || expression instanceof StringLiteralExpression;
    }

    /**
     * One captured enclosing value: the read-only carrier the desugar threads from the capture analysis (which
     * discovers it) to the satellite synthesis (which adds its field + constructor parameter) and the body
     * rewrite (which reads the field). All three model nodes are built once, here, so a given capture is one
     * {@code val$<name>} field, one constructor parameter, and one original enclosing reference.
     * <ul>
     *   <li>{@link #field()} — the {@code private final val$<name>} field on the satellite;</li>
     *   <li>{@link #parameter()} — the matching synthetic constructor parameter that seeds the field;</li>
     *   <li>{@link #valueExpression()} — the ORIGINAL enclosing reference (a
     *       {@link LocalVariableReferenceExpression} / {@link MethodParameterReferenceExpression}), valid in the
     *       enclosing method's scope, passed at the {@code new Outer$anonN(...)} site.</li>
     * </ul>
     */
    private record Capture(
            @NotNull KekropClassField field,
            @NotNull KekropMethodParameter parameter,
            @NotNull KekropExpression valueExpression) {

        /**
         * Builds a capture for the enclosing variable {@code name} of type {@code type}, first seen at the
         * reference {@code original}. The field and constructor parameter both take the {@code val$<name>}
         * scheme (javac's convention); a {@code private final} field, a plain parameter.
         */
        @NotNull
        static Capture of(
                @NotNull String name,
                @NotNull KekropType type,
                @NotNull KekropExpression original) {
            String syntheticName = "val$" + name;
            KekropClassField field =
                    new KekropClassFieldBuilder(syntheticName, type)
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withModifier(KekropModifier.FINAL)
                            .build();
            KekropMethodParameter parameter =
                    new KekropMethodParameterBuilder(syntheticName, type).build();
            return new Capture(field, parameter, original);
        }
    }

    /**
     * A sound, fail-closed <b>free-variable analysis</b> over one anonymous body. It threads a mutable set of
     * bound names down the tree — a nested block / loop / catch scope gets its own copy so a name it declares
     * does not leak out — and a reference to a name not in that set is a <b>capture</b> of an enclosing local or
     * parameter, recorded (ordered, first-seen wins) into the supplied map. Any node form it does not explicitly
     * recognise as capture-free is rejected outright: a {@code this}/{@code super}/field reference or an
     * instance-method call is a capture of the enclosing <b>instance</b>, which the model cannot denote distinct
     * from the satellite's own {@code this} and is therefore out of scope; a lambda, a method
     * reference or a future node type is likewise not provably capturable and is rejected. It never mutates the
     * model — it only reads, records into the caller's map, and throws.
     */
    private static final class CaptureAnalysis {

        @NotNull private final String supertypeQName;

        @NotNull private final String outerQName;

        CaptureAnalysis(@NotNull String supertypeQName, @NotNull String outerQName) {
            this.supertypeQName = supertypeQName;
            this.outerQName = outerQName;
        }

        /** Analyses one method body into {@code out}, seeded with the body's own fields plus this method's parameters. */
        void collectMethod(
                @NotNull KekropPlainMethod method,
                @NotNull Set<String> boundFields,
                @NotNull Map<String, Capture> out) {
            Set<String> bound = new HashSet<>(boundFields);
            for (KekropMethodParameter parameter : method.getParameterList()) {
                bound.add(parameter.getName());
            }
            for (KekropStatement statement : method.getStatementList()) {
                collectStatement(statement, bound, out);
            }
        }

        /**
         * Whether {@code statement}, analysed under {@code bound}, contains any capture — used by the rewriter to
         * decide, for a form it does not itself rebuild, between passing it through verbatim (capture-free) and
         * rejecting it (a capture it cannot express). Runs on a throwaway map; still throws fail-fast on an
         * enclosing-instance / unprovable form.
         */
        boolean capturesWithin(@NotNull KekropStatement statement, @NotNull Set<String> bound) {
            Map<String, Capture> probe = new HashMap<>();
            collectStatement(statement, new HashSet<>(bound), probe);
            return !probe.isEmpty();
        }

        private void collectStatement(
                @NotNull KekropStatement statement,
                @NotNull Set<String> bound,
                @NotNull Map<String, Capture> out) {
            if (statement instanceof BlockStatement block) {
                // A nested block introduces its own scope: names it declares must not leak to
                // siblings.
                Set<String> blockBound = new HashSet<>(bound);
                for (KekropStatement inner : block.getStatements()) {
                    collectStatement(inner, blockBound, out);
                }
            } else if (statement instanceof VariableDefinitionStatement definition) {
                // A local is not in scope inside its own initializer — analyse the initializer,
                // then bind.
                collectExpression(definition.getInitializer(), bound, out);
                bound.add(definition.getLocalVariable().getName());
            } else if (statement instanceof VariableDeclarationStatement declaration) {
                bound.add(declaration.getLocalVariable().getName());
            } else if (statement instanceof VariableAssignmentStatement assignment) {
                collectExpression(assignment.getTarget(), bound, out);
                collectExpression(assignment.getValue(), bound, out);
            } else if (statement instanceof ReturnStatement returnStatement) {
                collectExpression(returnStatement.getExpression(), bound, out);
            } else if (statement instanceof ThrowStatement throwStatement) {
                collectExpression(throwStatement.getExpression(), bound, out);
            } else if (statement instanceof YieldStatement yieldStatement) {
                collectExpression(yieldStatement.getExpression(), bound, out);
            } else if (statement instanceof AssertStatement assertStatement) {
                collectExpression(assertStatement.getCondition(), bound, out);
                collectExpression(assertStatement.getDetail(), bound, out);
            } else if (statement instanceof IfStatement ifStatement) {
                collectExpression(ifStatement.getCondition(), bound, out);
                collectStatement(ifStatement.getThenStatement(), bound, out);
                KekropStatement elseStatement = ifStatement.getElseStatement();
                if (elseStatement != null) {
                    collectStatement(elseStatement, bound, out);
                }
            } else if (statement instanceof WhileStatement whileStatement) {
                collectExpression(whileStatement.getCondition(), bound, out);
                collectStatement(whileStatement.getBody(), bound, out);
            } else if (statement instanceof DoWhileStatement doWhile) {
                collectStatement(doWhile.getBody(), bound, out);
                collectExpression(doWhile.getCondition(), bound, out);
            } else if (statement instanceof ForStatement forStatement) {
                Set<String> forBound = new HashSet<>(bound);
                if (forStatement.getInitialization() != null) {
                    collectStatement(forStatement.getInitialization(), forBound, out);
                }
                collectExpression(forStatement.getCondition(), forBound, out);
                collectExpression(forStatement.getUpdate(), forBound, out);
                collectStatement(forStatement.getBody(), forBound, out);
            } else if (statement instanceof EnhancedForStatement enhancedFor) {
                collectExpression(enhancedFor.getIterable(), bound, out);
                Set<String> forBound = new HashSet<>(bound);
                forBound.add(enhancedFor.getVariable().getName());
                collectStatement(enhancedFor.getBody(), forBound, out);
            } else if (statement instanceof SwitchStatement switchStatement) {
                collectExpression(switchStatement.getSelector(), bound, out);
                for (SwitchCase switchCase : switchStatement.getCases()) {
                    for (KekropExpression label : switchCase.getLabels()) {
                        collectExpression(label, bound, out);
                    }
                    for (KekropStatement caseStatement : switchCase.getStatements()) {
                        collectStatement(caseStatement, bound, out);
                    }
                }
            } else if (statement instanceof SynchronizedStatement synchronizedStatement) {
                collectExpression(synchronizedStatement.getLock(), bound, out);
                collectStatement(synchronizedStatement.getBody(), bound, out);
            } else if (statement instanceof LabeledStatement labeled) {
                collectStatement(labeled.getStatement(), bound, out);
            } else if (statement instanceof TryStatement tryStatement) {
                Set<String> tryBound = new HashSet<>(bound);
                for (KekropStatement resource : tryStatement.getResources()) {
                    collectStatement(resource, tryBound, out);
                }
                collectStatement(tryStatement.getTryBlock(), tryBound, out);
                for (CatchClause clause : tryStatement.getCatchClauses()) {
                    Set<String> catchBound = new HashSet<>(bound);
                    catchBound.add(clause.getParameterName());
                    collectStatement(clause.getBody(), catchBound, out);
                }
                KekropStatement finallyBlock = tryStatement.getFinallyBlock();
                if (finallyBlock != null) {
                    collectStatement(finallyBlock, bound, out);
                }
            } else if (statement instanceof KekropExpression expression) {
                // A bare expression-statement (an expression used for its side effect).
                collectExpression(expression, bound, out);
            } else if (!(statement instanceof EmptyStatement
                    || statement instanceof BreakStatement
                    || statement instanceof ContinueStatement)) {
                // Control-flow leaves (empty/break/continue) carry no expression and bind no name —
                // capture-free;
                // any other statement form is fail-closed (an opaque UnparsedStatement, a
                // this()/super() delegation
                // that should never reach a method body, or a future node type) — rejected rather
                // than reshaped blind.
                throw reject(
                        "its body uses an unsupported statement ("
                                + statement.getClass().getSimpleName()
                                + ") the capture analysis cannot prove is safe to reshape");
            }
        }

        private void collectExpression(
                @Nullable KekropExpression expression,
                @NotNull Set<String> bound,
                @NotNull Map<String, Capture> out) {
            if (expression == null) {
                return;
            }
            if (expression instanceof LocalVariableReferenceExpression localRef) {
                recordCapture(
                        localRef.getLocalVariable().getName(),
                        localRef.getLocalVariable().getType(),
                        localRef,
                        bound,
                        out);
            } else if (expression instanceof MethodParameterReferenceExpression paramRef) {
                recordCapture(
                        paramRef.getMethodParameter().getName(),
                        paramRef.getMethodParameter().getType(),
                        paramRef,
                        bound,
                        out);
            } else if (expression instanceof BinaryOperationExpression binary) {
                collectExpression(binary.getLeft(), bound, out);
                collectExpression(binary.getRight(), bound, out);
            } else if (expression instanceof UnaryOperationExpression unary) {
                collectExpression(unary.getExpression(), bound, out);
            } else if (expression instanceof CastExpression cast) {
                collectExpression(cast.getExpression(), bound, out);
            } else if (expression instanceof ConditionalExpression conditional) {
                collectExpression(conditional.getCondition(), bound, out);
                collectExpression(conditional.getTrueExpression(), bound, out);
                collectExpression(conditional.getFalseExpression(), bound, out);
            } else if (expression instanceof InstanceOfExpression instanceOf) {
                collectExpression(instanceOf.getExpression(), bound, out);
                String patternVariable = instanceOf.getPatternVariableName();
                if (patternVariable != null) {
                    bound.add(patternVariable);
                }
            } else if (expression instanceof ArrayAccessExpression arrayAccess) {
                collectExpression(arrayAccess.getTarget(), bound, out);
                collectExpression(arrayAccess.getIndex(), bound, out);
            } else if (expression instanceof NewArrayExpression newArray) {
                for (KekropExpression dimension : newArray.getDimensions()) {
                    collectExpression(dimension, bound, out);
                }
                for (KekropExpression initializer : newArray.getInitializers()) {
                    collectExpression(initializer, bound, out);
                }
            } else if (expression instanceof AssignmentExpression assignment) {
                collectExpression(assignment.getLeftHandSide(), bound, out);
                collectExpression(assignment.getExpression(), bound, out);
            } else if (expression instanceof ExternalMethodInvocationExpression external) {
                // The owner is an explicit type (a static/external call), never the enclosing
                // instance; the
                // (optional) receiver expression and the arguments still carry any nested captures.
                collectExpression(external.getTarget(), bound, out);
                for (KekropExpression argument : external.getArguments()) {
                    collectExpression(argument, bound, out);
                }
            } else if (expression instanceof NewExpression newExpression) {
                if (newExpression.getBody() != null) {
                    throw reject(
                            "its body creates a nested anonymous class (new "
                                    + newExpression.getType().getName()
                                    + "(){...}) the capture analysis does not descend into");
                }
                for (KekropExpression argument : newExpression.getArguments()) {
                    collectExpression(argument, bound, out);
                }
            } else if (!isCaptureFreeLeaf(expression)) {
                // A literal or static class reference is capture-free (no sub-expression, no name);
                // anything else —
                // a this/super/field reference (a capture of the enclosing INSTANCE, out of scope),
                // a
                // lambda, a method reference, or an intra-project instance-method call whose
                // implicit receiver could
                // be the enclosing this, or a future node type — is not provably capturable and is
                // fail-closed.
                throw reject(
                        "its body uses an unsupported expression ("
                                + expression.getClass().getSimpleName()
                                + ") the capture analysis cannot handle (a"
                                + " capture of the enclosing instance — this/an enclosing field/an instance-method call"
                                + " — is out of scope; a lambda or method reference likewise)");
            }
        }

        private void recordCapture(
                @NotNull String name,
                @NotNull KekropType type,
                @NotNull KekropExpression original,
                @NotNull Set<String> bound,
                @NotNull Map<String, Capture> out) {
            if (bound.contains(name)) {
                // A name the body itself binds (its own field, a parameter, a declared local) is
                // not a capture.
                return;
            }
            out.computeIfAbsent(name, key -> Capture.of(key, type, original));
        }

        private static boolean isCaptureFreeLeaf(@NotNull KekropExpression expression) {
            return expression instanceof StaticClassReference
                    || expression instanceof ClassLiteralExpression
                    || expression instanceof EnumLiteralExpression
                    || expression instanceof IntLiteralExpression
                    || expression instanceof LongLiteralExpression
                    || expression instanceof FloatLiteralExpression
                    || expression instanceof DoubleLiteralExpression
                    || expression instanceof BooleanLiteralExpression
                    || expression instanceof CharLiteralExpression
                    || expression instanceof StringLiteralExpression
                    || expression instanceof NullExpression;
        }

        @NotNull
        private EngineException reject(@NotNull String reason) {
            return new EngineException(
                    "cannot desugar anonymous class new "
                            + supertypeQName
                            + "(){...} on "
                            + outerQName
                            + ": "
                            + reason);
        }
    }

    /**
     * Rewrites a <b>capturing</b> anonymous body so each read of a captured enclosing local/parameter becomes a
     * read of the matching {@code val$<name>} field on the satellite's own {@code this}
     * ({@code FieldAccessorExpression(this, val$<name>)}). It threads the same bound-name scope as
     * {@link CaptureAnalysis} — a reference to a body-bound name is left untouched (shadowing respected) — and
     * rebuilds each affected statement/expression bottom-up through the model's existing public builders,
     * returning the same instance where a subtree is unchanged.
     * <p>
     * It rebuilds the straight-line and branching forms a handler-generated SAM body realistically uses. A form
     * it does not itself rebuild (a loop / switch / try, or an {@code instanceof}/array-creation/external-call
     * expression) is passed through verbatim when it is capture-free, and rejected fail-fast when a capture sits
     * inside it (that shape is out of scope for, never silently mis-emitted). It is reached only for a
     * capturing body; a non-capturing body keeps the verbatim hoist.
     */
    private static final class CaptureRewriter {

        @NotNull private final CaptureAnalysis analysis;

        @NotNull private final Map<String, Capture> captures;

        @NotNull private final String supertypeQName;

        @NotNull private final String outerQName;

        CaptureRewriter(
                @NotNull CaptureAnalysis analysis,
                @NotNull Map<String, Capture> captures,
                @NotNull String supertypeQName,
                @NotNull String outerQName) {
            this.analysis = analysis;
            this.captures = captures;
            this.supertypeQName = supertypeQName;
            this.outerQName = outerQName;
        }

        /** Rewrites one hoisted method body, seeded with the body's own fields plus this method's parameters. */
        @NotNull
        KekropStatementList rewriteMethod(
                @NotNull KekropPlainMethod method, @NotNull Set<String> boundFields) {
            Set<String> bound = new HashSet<>(boundFields);
            for (KekropMethodParameter parameter : method.getParameterList()) {
                bound.add(parameter.getName());
            }
            KekropStatementList out = KekropStatementList.of();
            for (KekropStatement statement : method.getStatementList()) {
                out.add(rewriteStatement(statement, bound));
            }
            return out;
        }

        @NotNull
        private KekropStatement rewriteStatement(
                @NotNull KekropStatement statement, @NotNull Set<String> bound) {
            return switch (statement) {
                case BlockStatement block -> {
                    // A nested block is its own scope: a name it declares must not leak to a
                    // sibling.
                    Set<String> blockBound = new HashSet<>(bound);
                    BlockStatementBuilder builder = new BlockStatementBuilder();
                    for (KekropStatement inner : block.getStatements()) {
                        builder.withStatement(rewriteStatement(inner, blockBound));
                    }
                    yield builder.build();
                }
                case VariableDefinitionStatement definition -> {
                    // The initializer is rewritten before the local is bound (it cannot read the
                    // not-yet-defined
                    // local); then the name shadows any equally-named capture for the following
                    // siblings.
                    KekropExpression initializer =
                            rewriteExpression(definition.getInitializer(), bound);
                    bound.add(definition.getLocalVariable().getName());
                    yield new VariableDefinitionStatementBuilder()
                            .withLocalVariable(definition.getLocalVariable())
                            .withInitializer(
                                    Objects.requireNonNull(initializer, "rewritten initializer"))
                            .build();
                }
                case VariableDeclarationStatement declaration -> {
                    bound.add(declaration.getLocalVariable().getName());
                    yield statement;
                }
                case VariableAssignmentStatement assignment -> {
                    rejectCapturedWriteTarget(assignment.getTarget(), bound);
                    yield new VariableAssignmentStatementBuilder()
                            .withTarget(rewriteExpression(assignment.getTarget(), bound))
                            .withValue(rewriteExpression(assignment.getValue(), bound))
                            .build();
                }
                case ReturnStatement returnStatement -> {
                    KekropExpression value = returnStatement.getExpression();
                    if (value == null) {
                        yield returnStatement;
                    }
                    yield new ReturnStatementBuilder()
                            .withExpression(rewriteExpression(value, bound))
                            .build();
                }
                case ThrowStatement throwStatement ->
                        new ThrowStatementBuilder()
                                .withExpression(
                                        rewriteExpression(throwStatement.getExpression(), bound))
                                .build();
                case YieldStatement yieldStatement ->
                        new YieldStatementBuilder()
                                .withExpression(
                                        rewriteExpression(yieldStatement.getExpression(), bound))
                                .build();
                case IfStatement ifStatement -> {
                    IfStatementBuilder builder =
                            new IfStatementBuilder()
                                    .withCondition(
                                            rewriteExpression(ifStatement.getCondition(), bound))
                                    .withThenStatement(
                                            rewriteStatement(
                                                    ifStatement.getThenStatement(), bound));
                    KekropStatement elseStatement = ifStatement.getElseStatement();
                    if (elseStatement != null) {
                        builder.withElseStatement(rewriteStatement(elseStatement, bound));
                    }
                    yield builder.build();
                }
                case EmptyStatement ignored -> statement;
                case BreakStatement ignored -> statement;
                case ContinueStatement ignored -> statement;
                case KekropExpression expression ->
                        // A bare expression-statement.
                        rewriteExpression(expression, bound);
                // A form this rewriter does not rebuild: verbatim if capture-free, else out of
                // scope for
                default -> passthroughStatement(statement, bound);
            };
        }

        @NotNull
        private KekropExpression rewriteExpression(
                @NotNull KekropExpression expression, @NotNull Set<String> bound) {
            return switch (expression) {
                case LocalVariableReferenceExpression localRef ->
                        rewriteReference(localRef.getLocalVariable().getName(), expression, bound);
                case MethodParameterReferenceExpression paramRef ->
                        rewriteReference(
                                paramRef.getMethodParameter().getName(), expression, bound);
                case BinaryOperationExpression binary ->
                        new BinaryOperationExpressionBuilder()
                                .withLeft(rewriteExpression(binary.getLeft(), bound))
                                .withOperator(binary.getOperator())
                                .withRight(rewriteExpression(binary.getRight(), bound))
                                .build();
                case UnaryOperationExpression unary -> {
                    if (unary.getOperator() == UnaryOperator.INCREMENT
                            || unary.getOperator() == UnaryOperator.DECREMENT) {
                        // ++/-- mutates its operand: a captured value is effectively final, so a ++
                        // on it would be
                        // a putfield on the final synthetic field outside <init> (a non-loadable
                        // class).
                        rejectCapturedWriteTarget(unary.getExpression(), bound);
                    }
                    yield new UnaryOperationExpressionBuilder()
                            .withExpression(rewriteExpression(unary.getExpression(), bound))
                            .withOperator(unary.getOperator())
                            .withPrefix(unary.isPrefix())
                            .build();
                }
                case CastExpression cast ->
                        new CastExpressionBuilder()
                                .withType(cast.getType())
                                .withExpression(rewriteExpression(cast.getExpression(), bound))
                                .build();
                case ConditionalExpression conditional ->
                        new ConditionalExpressionBuilder()
                                .withCondition(rewriteExpression(conditional.getCondition(), bound))
                                .withTrueExpression(
                                        rewriteExpression(conditional.getTrueExpression(), bound))
                                .withFalseExpression(
                                        rewriteExpression(conditional.getFalseExpression(), bound))
                                .build();
                case ArrayAccessExpression arrayAccess ->
                        new ArrayAccessExpressionBuilder()
                                .withTarget(rewriteExpression(arrayAccess.getTarget(), bound))
                                .withIndex(rewriteExpression(arrayAccess.getIndex(), bound))
                                .build();
                case AssignmentExpression assignment -> {
                    // Covers a plain `=` and every compound `+=`/`-=`/… whose left-hand side is the
                    // write target.
                    rejectCapturedWriteTarget(assignment.getLeftHandSide(), bound);
                    yield new AssignmentExpressionBuilder()
                            .withLeftHandSide(
                                    rewriteExpression(assignment.getLeftHandSide(), bound))
                            .withOperator(assignment.getOperator())
                            .withExpression(rewriteExpression(assignment.getExpression(), bound))
                            .build();
                }
                case NewExpression newExpression when newExpression.getBody() == null -> {
                    NewExpressionBuilder builder =
                            new NewExpressionBuilder().withType(newExpression.getType());
                    for (KekropExpression argument : newExpression.getArguments()) {
                        builder.withArgument(rewriteExpression(argument, bound));
                    }
                    yield builder.build();
                }
                default -> {
                    if (CaptureAnalysis.isCaptureFreeLeaf(expression)) {
                        yield expression;
                    }
                    // A form this rewriter does not rebuild: verbatim if capture-free, else out of
                    // scope for
                    yield passthroughExpression(expression, bound);
                }
            };
        }

        /**
         * Rewrites a variable/parameter reference: a body-bound name (a shadowing local/parameter) is left as
         * is; a captured name becomes a read of its synthetic field on {@code this}. A name that is neither is a
         * binding form the rewriter did not track (e.g. an {@code instanceof} pattern in an unsupported
         * position) — rejected fail-fast rather than mis-bound.
         */
        @NotNull
        private KekropExpression rewriteReference(
                @NotNull String name,
                @NotNull KekropExpression original,
                @NotNull Set<String> bound) {
            if (bound.contains(name)) {
                return original;
            }
            Capture capture = captures.get(name);
            if (capture == null) {
                throw new EngineException(
                        "cannot desugar anonymous class new "
                                + supertypeQName
                                + "(){...} on "
                                + outerQName
                                + ": the reference to '"
                                + name
                                + "' sits in a binding form the capture"
                                + " rewrite does not track — out of scope");
            }
            return new FieldAccessorExpressionBuilder()
                    .withTarget(new ThisExpressionBuilder().build())
                    .withField(capture.field())
                    .build();
        }

        /**
         * Rejects an assignment / increment whose write target is a captured enclosing local or parameter. A
         * captured value is <b>effectively final</b>: it is carried in a {@code private final} synthetic field
         * set only in the satellite's constructor, so rewriting a write to it (a {@code putfield} on a final
         * field outside {@code <init>}) would emit a class that fails to load ({@code VerifyError} /
         * {@code IllegalAccessError}) — which {@code ClassFile.verify} does not catch. So it
         * is turned into a located build failure rather than a non-loadable class (same principle as the
         * cross-package no-arg constructor guard). Only a <b>direct</b> reference target is a write to the
         * captured variable itself; an array-element or field target on a captured receiver only <i>reads</i>
         * the captured value and stays supported.
         */
        private void rejectCapturedWriteTarget(
                @NotNull KekropExpression target, @NotNull Set<String> bound) {
            String name = directReferenceName(target);
            if (name != null && !bound.contains(name) && captures.containsKey(name)) {
                throw new EngineException(
                        "cannot desugar anonymous class new "
                                + supertypeQName
                                + "(){...} on "
                                + outerQName
                                + ": its body writes to the captured variable '"
                                + name
                                + "', which is"
                                + " unsupported — a captured value is effectively final (carried in a final val$ field)");
            }
        }

        /** The name of a direct local/parameter reference, or {@code null} for any other expression. */
        @Nullable
        private static String directReferenceName(@NotNull KekropExpression expression) {
            if (expression instanceof LocalVariableReferenceExpression localRef) {
                return localRef.getLocalVariable().getName();
            }
            if (expression instanceof MethodParameterReferenceExpression paramRef) {
                return paramRef.getMethodParameter().getName();
            }
            return null;
        }

        @NotNull
        private KekropStatement passthroughStatement(
                @NotNull KekropStatement statement, @NotNull Set<String> bound) {
            if (analysis.capturesWithin(statement, bound)) {
                throw new EngineException(
                        "cannot desugar anonymous class new "
                                + supertypeQName
                                + "(){...} on "
                                + outerQName
                                + ": a capture inside an unsupported statement ("
                                + statement.getClass().getSimpleName()
                                + ") is out of scope");
            }
            return statement;
        }

        @NotNull
        private KekropExpression passthroughExpression(
                @NotNull KekropExpression expression, @NotNull Set<String> bound) {
            if (analysis.capturesWithin(expression, bound)) {
                throw new EngineException(
                        "cannot desugar anonymous class new "
                                + supertypeQName
                                + "(){...} on "
                                + outerQName
                                + ": a capture inside an unsupported expression ("
                                + expression.getClass().getSimpleName()
                                + ") is out of scope");
            }
            return expression;
        }
    }

    // --- Class-File API kind resolution (never classloads)
    // -------------------------------------------------------

    /**
     * Resolves {@code supertypeQName}'s model by reading its {@code .class} off the build classpath through
     * the run's class loader ({@code getResourceAsStream}) and parsing it via the Class-File API — never classloading it
     * (architecture invariant). The caller derives both the kind (class vs interface) and, for a class, the
     * accessible-constructor check from this one read. Memoized per run.
     *
     * @throws EngineException if the supertype's {@code .class} is absent from the build classpath, cannot be
     *                         read, or is malformed (a located failure naming the supertype)
     */
    @NotNull
    private KekropClass<?> resolveSupertypeModel(
            @NotNull String supertypeQName, @NotNull String outerQName) {
        KekropClass<?> cached = supertypeModelMemo.get(supertypeQName);
        if (cached != null) {
            return cached;
        }
        String resource = supertypeQName.replace('.', '/') + CLASS_RESOURCE_SUFFIX;
        byte[] classBytes;
        // getResourceAsStream (NOT classloading): the supertype is read as a resource and never
        // linked.
        try (InputStream in = classLoader.getResourceAsStream(resource)) {
            if (in == null) {
                throw new EngineException(
                        "cannot desugar anonymous class new "
                                + supertypeQName
                                + "(){...} on "
                                + outerQName
                                + ": no .class for supertype '"
                                + supertypeQName
                                + "' on the build classpath (the supertype must be resolvable via the Class-File API, never classloaded)");
            }
            classBytes = in.readAllBytes();
        } catch (IOException e) {
            throw new EngineException(
                    "cannot desugar anonymous class new "
                            + supertypeQName
                            + "(){...} on "
                            + outerQName
                            + ": failed to read supertype '"
                            + supertypeQName
                            + "' from the build classpath (resource "
                            + resource
                            + ")",
                    e);
        }
        KekropClass<?> model;
        try {
            model = mapper.read(classBytes);
        } catch (BytecodeException e) {
            throw new EngineException(
                    "cannot desugar anonymous class new "
                            + supertypeQName
                            + "(){...} on "
                            + outerQName
                            + ": failed to read supertype '"
                            + supertypeQName
                            + "' into the model (malformed or unsupported .class)",
                    e);
        }
        supertypeModelMemo.put(supertypeQName, model);
        return model;
    }

    /**
     * Fails fast when a <b>class</b> supertype {@code T} declares no no-argument constructor that the
     * synthetic {@code super()} in the satellite {@code Outer$anonN} can legally invoke, so that call would
     * otherwise fail to link at load. {@code ClassFile.verify} does not resolve cross-class methods (it
     * verifies each class in isolation), so an inaccessible or absent {@code T.<init>()V} would only surface
     * as a {@code NoSuchMethodError} / {@code IllegalAccessError} when the reloaded satellite is first
     * instantiated — this turns that into a located build failure.
     * <p>
     * Accessibility is evaluated <b>from the satellite's package</b>, which is the outer class's package
     * (the satellite {@code Outer$anonN} is a nested class of {@code Outer}, not of {@code T}). A no-arg
     * constructor counts as accessible iff:
     * <ul>
     *   <li>{@code public} — always reachable;</li>
     *   <li>{@code protected} — reachable, since the satellite is a subclass of {@code T} (JLS 6.6.2),
     *       including across packages;</li>
     *   <li><b>package-private</b> (default access) — reachable <b>only when {@code T} and the outer class
     *       share the same package</b> (derived from their qualified names). A cross-package package-private
     *       {@code super()} would throw {@code IllegalAccessError} at load, so it is rejected here (finding
     *       NEW-1);</li>
     *   <li>{@code private} — never reachable by a subclass, always rejected.</li>
     * </ul>
     * A non-plain-class supertype (an anonymous class cannot legally extend an enum/record anyway) is left to
     * the write-side/verifier guards.
     */
    private void verifyAccessibleNoArgConstructor(
            @NotNull KekropClass<?> supertypeModel,
            @NotNull String supertypeQName,
            @NotNull String outerQName) {
        if (!(supertypeModel instanceof KekropPlainClass plainSuper)) {
            return;
        }
        boolean samePackage = packageOf(supertypeQName).equals(packageOf(outerQName));
        for (KekropConstructor constructor : plainSuper.getConstructorList()) {
            if (constructor.getParameterList().isEmpty()
                    && noArgConstructorAccessibleFromSatellite(
                            constructor.getModifierList().getAccessLevel(), samePackage)) {
                return;
            }
        }
        throw new EngineException(
                "cannot desugar anonymous class new "
                        + supertypeQName
                        + "(){...} on "
                        + outerQName
                        + ": the class supertype '"
                        + supertypeQName
                        + "' declares no no-arg constructor"
                        + " accessible from the satellite's package ("
                        + packageOf(outerQName)
                        + "), so the synthetic"
                        + " super() would fail to link (NoSuchMethodError / IllegalAccessError) at load");
    }

    /**
     * Whether a no-arg constructor with {@code accessLevel} on the class supertype is invocable by the
     * satellite's synthetic {@code super()}, evaluated from the satellite's (== outer's) package.
     * Package-private is reachable only in the same package; {@code protected} is reachable across packages
     * because the satellite subclasses {@code T} (JLS 6.6.2); {@code private} never.
     */
    private static boolean noArgConstructorAccessibleFromSatellite(
            @NotNull AccessLevel accessLevel, boolean samePackage) {
        return switch (accessLevel) {
            case PUBLIC, PROTECTED -> true;
            case PACKAGE_PRIVATE -> samePackage;
            case PRIVATE -> false;
        };
    }

    /** The package segment of a qualified name (everything before the last {@code '.'}; {@code ""} if none). */
    @NotNull
    private static String packageOf(@NotNull String qName) {
        int lastDot = qName.lastIndexOf('.');
        return lastDot < 0 ? "" : qName.substring(0, lastDot);
    }

    // --- Small helpers
    // --------------------------------------------------------------------------------

    /**
     * A header-only qName stub (BYTECODE-NESTING-2 nesting stubs are qName-only): used as a nested / declaring back-link.
     */
    @NotNull
    private static KekropClass<?> qNameStub(@NotNull String qName) {
        return new KekropPlainClassBuilder(qName).build();
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    /** Whether a body is a single opaque {@link UnparsedStatement} — a read, existing body (BYTECODE-OPACITY-1). */
    private static boolean isOpaque(@NotNull ReadOnlyKekropStatementList body) {
        return body.size() == 1 && body.get(0) instanceof UnparsedStatement;
    }

    /**
     * Per-outer-class desugar state: the world (for satellite registration), the outer's qualified name (the
     * satellite naming root), the running satellite ordinal, and the satellite stubs to wire as the outer's
     * nested classes.
     */
    private static final class DesugarScope {

        @NotNull private final ClassWorld world;

        @NotNull private final String outerQName;

        @NotNull private final List<KekropClass<?>> satelliteStubs = new ArrayList<>();

        private int ordinal;

        /** The type parameters visible in the method whose body is being rewritten. */
        private List<KekropTypeParameter> enclosingVariables = List.of();

        DesugarScope(@NotNull ClassWorld world, @NotNull String outerQName) {
            this.world = world;
            this.outerQName = outerQName;
        }

        int nextOrdinal() {
            return ++ordinal;
        }
    }
}

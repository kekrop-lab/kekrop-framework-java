package org.kekrop.bytecode.write;

import java.lang.classfile.CodeBuilder;
import java.lang.classfile.Label;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpression;
import org.kekrop.model.ast.expression.assignment.AssignmentExpression;
import org.kekrop.model.ast.expression.assignment.AssignmentOperator;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpression;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpression;
import org.kekrop.model.ast.expression.operator.UnaryOperator;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpression;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatement;
import org.kekrop.model.ast.statement.break_.BreakStatement;
import org.kekrop.model.ast.statement.continue_.ContinueStatement;
import org.kekrop.model.ast.statement.do_.DoWhileStatement;
import org.kekrop.model.ast.statement.for_.ForStatement;
import org.kekrop.model.ast.statement.if_.IfStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatement;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocation;
import org.kekrop.model.ast.statement.switch_.SwitchStatement;
import org.kekrop.model.ast.statement.thisconstructorinvocation.ThisConstructorInvocation;
import org.kekrop.model.ast.statement.throw_.ThrowStatement;
import org.kekrop.model.ast.statement.try_.CatchClause;
import org.kekrop.model.ast.statement.try_.TryStatement;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatement;
import org.kekrop.model.ast.statement.variable.declaration.VariableDeclarationStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatement;
import org.kekrop.model.ast.statement.while_.WhileStatement;
import org.kekrop.model.ast.switch_.SwitchCase;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Write-side lowering of a single {@link KekropStatement} into JVM instructions on a
 * {@link CodeBuilder}. Standalone — parallel to the annotation pair and the
 * signature pair — and driven by {@link MethodBodyEmitter}; delegates expression lowering to
 * {@link ExpressionEmitter}.
 * <p>
 * <strong>Context-aware.</strong> The per-body {@link LoweringContext} carries the owning class — a
 * {@code super(...)}/{@code this(...)} invocation stores no target class (derived from the owner: super → its
 * superclass, this → itself; BYTECODE-CONSTRUCTORS-1), and a {@code this.field} write needs the
 * owner too — plus the body's local-variable names.
 * <p>
 * <strong>Structured flow through the builder.</strong> Every scope is a {@code block} of the
 * {@code CodeBuilder}: a local declared in it is allocated with {@code allocateLocal} and its slot is released
 * when the block ends, so sibling scopes reuse slots; a loop uses its block's start label as the loop head and
 * its break label as the exit. The statement lowerings track no operand-stack height and emit no stack-map frame:
 * the builder computes {@code max_stack}, {@code max_locals} and the {@code StackMapTable}
 * (BYTECODE-LOWERING-2). Labels of their own are created only where the jump code needs them: the
 * {@code &&}/{@code ||} jump code, the {@code continue} target, the {@code switch} dispatch and the
 * exception ranges. The {@code finally} duplication and the try-with-resources expansion are done here, not by
 * the builder's {@code trying}.
 * <p>
 * <strong>Scope so far:</strong> {@link ReturnStatement} (bare, or of any expression
 * {@link ExpressionEmitter} supports), {@link SuperConstructorInvocation} and
 * {@link ThisConstructorInvocation} with or without arguments (the {@code <init>} descriptor is synthesised
 * from the argument expression types, as {@code new T(args)} does), and the local-variable statements
 * {@link VariableDefinitionStatement} / {@link VariableDeclarationStatement} /
 * {@link VariableAssignmentStatement} (store/load of a local, and
 * {@code putfield}/{@code putstatic} for a field target, or an array-element store), and a {@link MethodInvocationExpression}
 * used as a bare expression statement (its result is popped), and a {@code ++}/{@code --} on a
 * local-variable lvalue used as an expression-statement (the value is discarded), and the control-flow statements
 * {@link IfStatement} / {@link ThrowStatement} / {@link BlockStatement} (branches, comparisons in condition context,
 * and {@code ATHROW}) and
 * {@link WhileStatement} / {@link DoWhileStatement} / {@link BreakStatement} / {@link ContinueStatement}
 * (loops with a single back edge and a loop-context stack of {@code continue}/{@code break}
 * labels) and {@link ForStatement} with a simple {@link AssignmentExpression} update (desugared
 * to a test-at-top loop whose {@code continue} runs the update) and a {@link SwitchStatement} — an int switch
 * via {@code tableswitch}/{@code lookupswitch} or a {@code String}/enum switch via a comparison
 * chain, both with C-style fall-through — and a {@link TryStatement} with
 * {@code catch} clauses, a {@code finally} and/or {@code resources} (an exception table,
 * finally duplication on every exit path, and a try-with-resources desugared per JLS
 * §14.20.3 into a synthetic resource close that reuses the finally machinery). Every other statement kind is
 * rejected fail-fast.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class StatementEmitter {

    private static final String OBJECT_INTERNAL_NAME = "java/lang/Object";
    private static final String STRING_DESCRIPTOR = "Ljava/lang/String;";
    private static final ClassDesc THROWABLE = ConstantDescs.CD_Throwable;
    private static final ClassDesc AUTO_CLOSEABLE = ClassDesc.of("java.lang.AutoCloseable");
    private static final MethodTypeDesc CLOSE = MethodTypeDesc.of(ConstantDescs.CD_void);
    private static final MethodTypeDesc ADD_SUPPRESSED =
            MethodTypeDesc.of(ConstantDescs.CD_void, THROWABLE);
    private static final MethodTypeDesc STRING_EQUALS =
            MethodTypeDesc.of(ConstantDescs.CD_boolean, ConstantDescs.CD_Object);

    /**
     * Fail-fast message for an argument of {@code super(...)}/{@code this(...)} that needs a stack-map frame
     * — see {@link #emitConstructorInvocation}.
     */
    private static final String FRAMES_BLOCKED_BEFORE_INIT =
            "an argument of super(...)/this(...) that needs a stack-map frame (a ternary ?:, a "
                    + "comparison, && or ||) is not supported: a frame emitted before the <init> call "
                    + "completes would have to type `this` as uninitializedThis (JVMS §4.10.1.4) over a "
                    + "non-empty operand stack, which the lowering does not describe "
                    + "(BYTECODE-CONSTRUCTORS-5, BYTECODE-CONSTRUCTORS-7)";

    private final ExpressionEmitter expressionEmitter = new ExpressionEmitter();

    /**
     * Lowers {@code statement} onto {@code cob}.
     *
     * @param cob       the code builder receiving the instructions — the builder of the scope the statement lives in
     * @param statement the statement to lower
     * @param context   the body's lowering context (owning class + local names)
     */
    void emit(
            @NotNull CodeBuilder cob,
            @NotNull KekropStatement statement,
            @NotNull LoweringContext context) {
        switch (statement) {
            case ReturnStatement returnStatement -> emitReturn(cob, returnStatement, context);
            case SuperConstructorInvocation superInvocation ->
                    emitConstructorInvocation(
                            cob,
                            superInvocation.getArguments(),
                            superTargetInternalName(context.owner()),
                            "super()",
                            context);
            case ThisConstructorInvocation thisInvocation ->
                    emitConstructorInvocation(
                            cob,
                            thisInvocation.getArguments(),
                            TypeMapper.toInternalName(context.owner().getType()),
                            "this()",
                            context);
            case VariableDefinitionStatement definition ->
                    emitVariableDefinition(cob, definition, context);
            // A bare declaration only reserves a slot; it emits no instruction (the JVM verifier
            // requires a
            // store before the local is read, which a later assignment/definition provides).
            case VariableDeclarationStatement declaration ->
                    context.declare(cob, declaration.getLocalVariable());
            case VariableAssignmentStatement assignment ->
                    emitAssignment(cob, assignment.getTarget(), assignment.getValue(), context);
            case AssignmentExpression assignmentExpression ->
                    emitAssignmentExpression(cob, assignmentExpression, context);
            // A bare ++/-- (a for-update or `i++;`) mutates the lvalue and discards the value.
            case UnaryOperationExpression unary
                    when unary.getOperator() == UnaryOperator.INCREMENT
                            || unary.getOperator() == UnaryOperator.DECREMENT ->
                    expressionEmitter.emitIncrementDecrement(cob, unary, context, false);
            case MethodInvocationExpression invocation ->
                    emitExpressionStatementInvocation(cob, invocation, context);
            // A void external call used as a bare statement (`externalVoidCall();`) lowers exactly
            // like an
            // own-method expression-statement: lower the invocation, then discard the produced
            // value by width
            // (BYTECODE-CALLS-1). The opcode itself is resolved inside ExpressionEmitter via the
            // context's
            // ExternalCallResolver, identically to the value-position path.
            case ExternalMethodInvocationExpression externalInvocation ->
                    emitExpressionStatementInvocation(cob, externalInvocation, context);
            case IfStatement ifStatement -> emitIf(cob, ifStatement, context);
            case ThrowStatement throwStatement -> emitThrow(cob, throwStatement, context);
            case BlockStatement block -> emitBlock(cob, block, context);
            case WhileStatement whileStatement -> emitWhile(cob, whileStatement, context);
            case DoWhileStatement doWhileStatement -> emitDoWhile(cob, doWhileStatement, context);
            case ForStatement forStatement -> emitFor(cob, forStatement, context);
            case BreakStatement ignored -> {
                LoweringContext.BreakableContext target = context.breakContext();
                emitLoopJump(cob, context, target, target.breakLabel());
            }
            case ContinueStatement ignored -> {
                LoweringContext.BreakableContext target = context.continueContext();
                // continueContext() returns a loop, so its continue label is non-null.
                emitLoopJump(cob, context, target, Objects.requireNonNull(target.continueLabel()));
            }
            case SwitchStatement switchStatement -> emitSwitch(cob, switchStatement, context);
            case TryStatement tryStatement -> emitTry(cob, tryStatement, context);
            // Any statement kind without a dispatch branch above (e.g. enhanced-for, synchronized,
            // labeled)
            // is not yet lowered; reject it fail-fast rather than emitting silently-wrong bytecode.
            default ->
                    throw new UnsupportedOperationException(
                            "statement lowering is not supported for "
                                    + statement.getClass().getName());
        }
    }

    /**
     * Lowers a {@code return}: a bare {@code return;} ({@code RETURN}), or {@code return <value>} — the
     * value expression is lowered, then the type-appropriate return instruction is emitted (see
     * {@link #returnKindFor}).
     * <p>
     * <strong>Through a {@code finally}.</strong> A {@code return} inside a {@code finally}-protected
     * region leaves the method, so it crosses <em>every</em> enclosing {@code finally} (target depth 0); the
     * crossed {@code finally} is run first ({@link #emitAbruptExitThroughFinally}). For {@code return <value>}
     * the value is evaluated <em>inside</em> the protected region (an exception during evaluation must still run
     * the {@code finally}) and stashed in an anonymous local whose scope <strong>encloses</strong> the inlined
     * {@code finally} copy — so the {@code finally}, which may declare its own locals, cannot clobber the pending
     * return value (JLS §14.20.2). The value is reloaded after the {@code finally} and returned.
     */
    private void emitReturn(
            @NotNull CodeBuilder cob,
            @NotNull ReturnStatement returnStatement,
            @NotNull LoweringContext context) {
        KekropExpression value = returnStatement.getExpression();
        if (!context.inFinallyProtectedRegion()) {
            if (value == null) {
                cob.return_();
                return;
            }
            expressionEmitter.emit(cob, value, context);
            cob.return_(returnKindFor(value));
            return;
        }
        // A bare return crosses the finally with no value to preserve.
        if (value == null) {
            emitAbruptExitThroughFinally(cob, context, 0, CodeBuilder::return_);
            return;
        }
        // Stash the value across the finally. The stash scope encloses the inlined finally copy so
        // the value slot
        // sits below — and survives — the finally's locals.
        cob.block(stashScope -> {
            expressionEmitter.emit(stashScope, value, context);
            TypeKind kind = returnKindFor(value);
            int slot = stashScope.allocateLocal(kind);
            stashScope.storeLocal(kind, slot);
            emitAbruptExitThroughFinally(
                    stashScope,
                    context,
                    0,
                    exit -> {
                        exit.loadLocal(kind, slot);
                        exit.return_(kind);
                    });
        });
    }

    /**
     * Lowers a {@code break}/{@code continue} jump to {@code target}. When the jump stays
     * within the current {@code finally} nesting it is a plain {@code goto}; when it exits one or more
     * {@code finally}-protected regions (its target was entered at a shallower depth) the crossed {@code finally}
     * is inlined first ({@link #emitAbruptExitThroughFinally}), then the {@code goto}.
     */
    private void emitLoopJump(
            @NotNull CodeBuilder cob,
            @NotNull LoweringContext context,
            @NotNull LoweringContext.BreakableContext target,
            @NotNull Label targetLabel) {
        if (context.finallyDepth() > target.finallyDepth()) {
            emitAbruptExitThroughFinally(
                    cob, context, target.finallyDepth(), exit -> exit.goto_(targetLabel));
            return;
        }
        cob.goto_(targetLabel);
    }

    /**
     * Inlines the {@code finally} copies an abrupt exit crosses, in their own carved-out exception-table gap,
     * then runs the exit's terminal instruction. The crossed scopes are the innermost
     * {@code finallyDepth() - targetDepth} ones; each is popped (so a nested abrupt exit inside the
     * {@code finally} sees only the outer scopes), its copy emitted after a fresh {@code gapStart} label, and
     * re-pushed afterwards with the {@code [gapStart, exitEnd]} gap recorded — {@code exitEnd} sits just past the
     * last thing emitted (the terminal, or the last emitted {@code finally} copy — see below), so everything
     * from the {@code finally} onward is excluded from that {@code try}'s protected range and a {@code finally}
     * that throws is not re-entered.
     * <p>
     * <strong>Multi-cross.</strong> An exit crossing several nested finallies inlines them all,
     * innermost first — so {@code gapStart_inner < gapStart_outer} and the inner {@code finally} copy (sitting
     * between the two gap starts) stays inside the outer {@code try}'s protected range while being excluded from
     * the inner one: an exception the inner {@code finally} throws still runs the outer {@code finally}.
     * <p>
     * <strong>A crossed {@code finally} that cannot itself complete normally (JLS §14.20.2/§14.21).</strong> A
     * {@code finally} block ending in its own {@code return}/{@code throw}/{@code break}/{@code continue}
     * overrides the abrupt exit it interrupts — and, per §14.20.2, it also <em>suppresses every remaining outer
     * {@code finally}</em> the original exit would otherwise have crossed: the unwind stops there. So the loop
     * checks {@link Flow#completesAbruptly(FinallyBody)} right after inlining each copy; on the first one that cannot
     * complete normally it stops immediately — no further (outer) {@code finally} copy is emitted and the
     * original exit's terminal ({@code emitTerminal}) is skipped, because that copy's own terminal already
     * decided the outcome. Emitting either afterward would be unreachable code. When every crossed
     * {@code finally} falls through (the common case,
     * and always true for the synthetic try-with-resources close, {@link ResourceCloseStatement}) behavior is
     * unchanged: every copy is inlined and the terminal runs last.
     */
    private void emitAbruptExitThroughFinally(
            @NotNull CodeBuilder cob,
            @NotNull LoweringContext context,
            int targetDepth,
            @NotNull Consumer<CodeBuilder> emitTerminal) {
        int crossed = context.finallyDepth() - targetDepth;
        List<LoweringContext.FinallyScope> popped = new ArrayList<>();
        List<Label> gapStarts = new ArrayList<>();
        // Innermost first: pop each crossed scope, mark its gap start, inline its finally copy —
        // stopping at the
        // first one that cannot itself complete normally (see the suppression note above).
        boolean suppressed = false;
        for (int k = 0; k < crossed; k++) {
            LoweringContext.FinallyScope scope = context.popFinally();
            popped.add(scope);
            Label gapStart = cob.newLabel();
            gapStarts.add(gapStart);
            context.bind(cob, gapStart);
            emitFinallyCopy(cob, scope.finallyBlock(), context);
            if (Flow.completesAbruptly(scope.finallyBlock())) {
                // This finally's own terminal already decided the outcome: no outer finally runs
                // (JLS §14.20.2)
                // and the original exit's terminal must not follow (it would be unreachable code).
                suppressed = true;
                break;
            }
        }
        if (!suppressed) {
            emitTerminal.accept(cob);
        }
        Label exitEnd = cob.newLabel();
        context.bind(cob, exitEnd);
        // Record each processed try's gap [gapStart_k, exitEnd] and restore the scope stack
        // (outermost first so
        // the innermost ends up back on top). Only the scopes actually popped above are touched
        // here; an outer
        // scope left on the stack by an early stop was never removed and needs no restoring.
        for (int k = 0; k < popped.size(); k++) {
            popped.get(k).addGap(gapStarts.get(k), exitEnd);
        }
        for (int k = popped.size() - 1; k >= 0; k--) {
            context.pushFinally(popped.get(k));
        }
    }

    /**
     * Lowers {@code <type> <name> = <init>}: the initializer is lowered onto the stack, the local is
     * allocated a slot, and a typed store consumes the value into that slot.
     */
    private void emitVariableDefinition(
            @NotNull CodeBuilder cob,
            @NotNull VariableDefinitionStatement definition,
            @NotNull LoweringContext context) {
        expressionEmitter.emit(cob, definition.getInitializer(), context);
        KekropLocalVariable local = definition.getLocalVariable();
        // Declare after lowering the initializer: the initializer cannot legally read the
        // not-yet-defined
        // local, and the store target is the freshly allocated slot.
        int slot = context.declare(cob, local);
        cob.storeLocal(kindOf(local.getType()), slot);
    }

    /**
     * Lowers a simple assignment {@code <target> = <value>} leaving <strong>nothing</strong> on the stack
     * (statement form): a local-variable target is a store into its slot; a field target is
     * {@code putfield}/{@code putstatic}; an array-element target is an array store. Any other
     * target kind is a later sub-slice. Shared by {@link VariableAssignmentStatement} and a simple
     * {@link AssignmentExpression} used as an expression-statement.
     */
    private void emitAssignment(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression target,
            @NotNull KekropExpression value,
            @NotNull LoweringContext context) {
        switch (target) {
            case LocalVariableReferenceExpression targetReference -> {
                expressionEmitter.emit(cob, value, context);
                KekropLocalVariable local = targetReference.getLocalVariable();
                cob.storeLocal(kindOf(local.getType()), context.slotOf(local));
            }
            case FieldAccessorExpression fieldAccess ->
                    emitFieldAssignment(cob, fieldAccess, value, context);
            case ArrayAccessExpression arrayAccess ->
                    emitArrayStore(cob, arrayAccess, value, context);
            default ->
                    throw new UnsupportedOperationException(
                            "only a local-variable, field or array-element assignment target is supported, not "
                                    + target.getClass().getName());
        }
    }

    /**
     * Lowers an {@link AssignmentExpression} used as an expression-statement (e.g. a {@code for} update):
     * a simple {@code =} assignment whose value is discarded — equivalent to the assignment statement,
     * leaving nothing on the stack. A compound assignment ({@code +=}, {@code -=}, …) needs a load-op-store
     * and is a later sub-slice; a value-producing use (an assignment nested in another expression) likewise.
     */
    private void emitAssignmentExpression(
            @NotNull CodeBuilder cob,
            @NotNull AssignmentExpression assignment,
            @NotNull LoweringContext context) {
        if (assignment.getOperator() != AssignmentOperator.ASSIGN) {
            throw new UnsupportedOperationException(
                    "a compound assignment '"
                            + assignment.getOperator().getValue()
                            + "' is a later sub-slice");
        }
        emitAssignment(cob, assignment.getLeftHandSide(), assignment.getExpression(), context);
    }

    /**
     * Lowers an array element write {@code array[index] = value}: the array reference, the index, the value,
     * then the typed array store keyed by the element type. The index is guarded to be an {@code int}.
     */
    private void emitArrayStore(
            @NotNull CodeBuilder cob,
            @NotNull ArrayAccessExpression arrayAccess,
            @NotNull KekropExpression value,
            @NotNull LoweringContext context) {
        expressionEmitter.emit(cob, arrayAccess.getTarget(), context);
        expressionEmitter.emitAbove(cob, arrayAccess.getIndex(), context);
        ArrayAccess.requireIntIndex(ExpressionTypes.descriptorOf(arrayAccess.getIndex()));
        expressionEmitter.emitAbove(cob, value, context);
        cob.arrayStore(Jvm.kind(ExpressionTypes.descriptorOf(arrayAccess)));
    }

    /**
     * Lowers a field write {@code <field> = <value>}: a static field is {@code putstatic} (value, then
     * store); an instance field is {@code putfield} (receiver, value, then store). The owner and descriptor
     * are derived from the modeled field plus the context ({@link FieldAccess}).
     */
    private void emitFieldAssignment(
            @NotNull CodeBuilder cob,
            @NotNull FieldAccessorExpression fieldAccess,
            @NotNull KekropExpression value,
            @NotNull LoweringContext context) {
        KekropField field = fieldAccess.getField();
        ClassDesc owner = Jvm.ofInternalName(FieldAccess.ownerInternalName(fieldAccess, context));
        ClassDesc fieldType = Jvm.classDesc(DescriptorErasure.accessDescriptor(fieldAccess));
        if (field.isStatic()) {
            expressionEmitter.emit(cob, value, context);
            cob.putstatic(owner, field.getName(), fieldType);
            return;
        }
        // putfield consumes objectref then value: lower the receiver beneath the value.
        // getTarget() is @Nullable only because a static field access carries no receiver; the
        // static case
        // returned above, so state that invariant rather than assume it.
        KekropExpression receiver =
                Objects.requireNonNull(
                        fieldAccess.getTarget(),
                        "a non-static field access carries a receiver target (the static case returned above)");
        expressionEmitter.emit(cob, receiver, context);
        expressionEmitter.emitAbove(cob, value, context);
        cob.putfield(owner, field.getName(), fieldType);
    }

    /**
     * Lowers a method invocation used as an expression statement ({@code foo();}): the call is lowered, then
     * its result is discarded — {@code POP} for a category-1 value, {@code POP2} for a category-2 value,
     * nothing for {@code void} (JVMS §6.5 {@code pop}/{@code pop2}). Shared by an own-method
     * {@link MethodInvocationExpression} and an {@link ExternalMethodInvocationExpression} — both
     * produce their value via {@link ExpressionEmitter} and report it through {@link ExpressionTypes#descriptorOf},
     * so the same width-based discard balances the stack for either.
     */
    private void emitExpressionStatementInvocation(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression invocation,
            @NotNull LoweringContext context) {
        expressionEmitter.emit(cob, invocation, context);
        switch (Jvm.slots(ExpressionTypes.descriptorOf(invocation))) {
            case 1:
                cob.pop();
                break;
            case 2:
                cob.pop2();
                break;
            default:
                break; // a void call leaves nothing to discard
        }
    }

    /**
     * Lowers an {@code if} / {@code if-else}. The condition is lowered as a conditional jump to the "false" target
     * ({@link ExpressionEmitter#emitConditionalJump}); each branch is a block of its own, so a local it declares is
     * out of scope at the merge. A {@code goto} past the {@code else} is emitted only where the then-branch can
     * complete normally ({@link Flow#fallsThrough}) — the back-end never leaves dead code after an unconditional
     * control transfer.
     */
    private void emitIf(
            @NotNull CodeBuilder cob,
            @NotNull IfStatement ifStatement,
            @NotNull LoweringContext context) {
        context.requireFrameAllowed();
        KekropStatement elseStatement = ifStatement.getElseStatement();

        if (elseStatement == null) {
            // No else: a false condition jumps straight to the merge, which the then-branch also
            // falls into.
            cob.block(thenBlock -> {
                expressionEmitter.emitConditionalJump(
                        thenBlock,
                        ifStatement.getCondition(),
                        thenBlock.breakLabel(),
                        false,
                        context);
                emit(thenBlock, ifStatement.getThenStatement(), context);
            });
            return;
        }

        boolean thenFalls = Flow.fallsThrough(ifStatement.getThenStatement());
        cob.block(ifBlock -> {
            ifBlock.block(thenBlock -> {
                expressionEmitter.emitConditionalJump(
                        thenBlock,
                        ifStatement.getCondition(),
                        thenBlock.breakLabel(),
                        false,
                        context);
                emit(thenBlock, ifStatement.getThenStatement(), context);
                // The then-branch must skip the else only if it can fall through to the merge; if
                // it ends in a
                // return/throw the goto would be unreachable dead code.
                if (thenFalls) {
                    thenBlock.goto_(ifBlock.breakLabel());
                }
            });
            ifBlock.block(elseBlock -> emit(elseBlock, elseStatement, context));
        });
    }

    /**
     * Lowers a {@code throw}: the throwable expression is lowered onto the stack, then {@code ATHROW}
     * (terminal — control does not continue).
     */
    private void emitThrow(
            @NotNull CodeBuilder cob,
            @NotNull ThrowStatement throwStatement,
            @NotNull LoweringContext context) {
        expressionEmitter.emit(cob, throwStatement.getExpression(), context);
        cob.athrow();
    }

    /**
     * Lowers a block: each statement in order. The block is its own scope — locals it defines are allocated
     * with the block's builder, so their slots are released on exit and neither leak into a later scope nor
     * block a sibling scope's slots.
     */
    private void emitBlock(
            @NotNull CodeBuilder cob,
            @NotNull BlockStatement block,
            @NotNull LoweringContext context) {
        cob.block(scope -> {
            for (KekropStatement statement : block.getStatements()) {
                emit(scope, statement, context);
            }
        });
    }

    /**
     * Lowers a {@code while} loop as test-at-top with a single back edge:
     * <pre>
     * start: if (!condition) goto break
     * &lt;body&gt;
     * goto start (only if the body can fall through)
     * break:
     * </pre>
     * The loop block's start label is both the loop head and the {@code continue} target; its break label is
     * the {@code break} target (and the condition's false branch). A local the body declares is out of scope on
     * the back edge and at the exit, because the body is a block of its own.
     */
    private void emitWhile(
            @NotNull CodeBuilder cob,
            @NotNull WhileStatement whileStatement,
            @NotNull LoweringContext context) {
        context.requireFrameAllowed();
        cob.block(loop -> {
            expressionEmitter.emitConditionalJump(
                    loop, whileStatement.getCondition(), loop.breakLabel(), false, context);
            loop.block(body -> {
                context.pushLoop(loop.startLabel(), loop.breakLabel());
                emit(body, whileStatement.getBody(), context);
                context.popBreakable();
            });
            // The back edge is reachable only if the body can fall through to it; a body that
            // always returns/
            // throws/breaks needs no goto (and emitting one would be unreachable dead code).
            if (Flow.fallsThrough(whileStatement.getBody())) {
                loop.goto_(loop.startLabel());
            }
        });
    }

    /**
     * Lowers a {@code do-while} loop as test-at-bottom with a single back edge:
     * <pre>
     * start: &lt;body&gt;
     * cond: if (condition) goto start
     * break:
     * </pre>
     * The body runs before the first test; {@code cond} is the {@code continue} target and the block's break label
     * the {@code break} target. As for {@code while}, body-declared locals are scoped to the body block.
     */
    private void emitDoWhile(
            @NotNull CodeBuilder cob,
            @NotNull DoWhileStatement doWhileStatement,
            @NotNull LoweringContext context) {
        context.requireFrameAllowed();
        cob.block(loop -> {
            Label condLabel = loop.newLabel();
            loop.block(body -> {
                context.pushLoop(condLabel, loop.breakLabel());
                emit(body, doWhileStatement.getBody(), context);
                context.popBreakable();
            });
            context.bind(loop, condLabel);
            expressionEmitter.emitConditionalJump(
                    loop, doWhileStatement.getCondition(), loop.startLabel(), true, context);
        });
    }

    /**
     * Lowers a classic {@code for} loop, desugared to a test-at-top loop with the update at the
     * bottom:
     * <pre>
     * &lt;init&gt;
     * start: if (!condition) goto break (no test when the condition is null = true)
     * &lt;body&gt;
     * update: &lt;update&gt;
     * goto start
     * break:
     * </pre>
     * The for-specific difference from {@code while}: {@code continue} targets {@code update} (the update
     * runs before the next test), not the condition. The {@code init} runs once and its declared variable is
     * in scope for the whole loop (condition/update/body) — it lives in the for block — but
     * <strong>not</strong> after the loop. A body-declared local is scoped out before the update.
     */
    private void emitFor(
            @NotNull CodeBuilder cob,
            @NotNull ForStatement forStatement,
            @NotNull LoweringContext context) {
        context.requireFrameAllowed();
        // The init-declared loop variable is for-scoped: its slot is released when the for block
        // ends.
        cob.block(forScope -> {
            KekropStatement initialization = forStatement.getInitialization();
            if (initialization != null) {
                emit(forScope, initialization, context);
            }
            forScope.block(loop -> {
                KekropExpression condition = forStatement.getCondition();
                if (condition != null) {
                    expressionEmitter.emitConditionalJump(
                            loop, condition, loop.breakLabel(), false, context);
                }
                // A null condition is an implicit `true`: no test, fall straight into the body
                // (needs a break to exit).

                Label updateLabel = loop.newLabel();
                loop.block(body -> {
                    context.pushLoop(updateLabel, loop.breakLabel());
                    emit(body, forStatement.getBody(), context);
                    context.popBreakable();
                });

                // continue lands here: run the update, then re-test the condition (the single back
                // edge).
                context.bind(loop, updateLabel);
                KekropExpression update = forStatement.getUpdate();
                if (update != null) {
                    // The update is an expression evaluated for its side effect; lowered as an
                    // expression-statement
                    // (a KekropExpression is a KekropStatement), its value is discarded.
                    emit(loop, update, context);
                }
                loop.goto_(loop.startLabel());
            });
        });
    }

    /**
     * Lowers a {@code switch} statement. The selector is evaluated, then dispatched to a
     * per-case label by one of two strategies and the case bodies are emitted in declaration order — so C-style
     * fall-through is the natural sequential flow and a {@code break} jumps to the end:
     * <ul>
     * <li><strong>int-category selector:</strong> a {@code tableswitch} (dense keys) or
     * {@code lookupswitch} (sparse) keyed by the int/char case constants.</li>
     * <li><strong>{@code String}/enum selector:</strong> a <strong>comparison chain</strong> — the
     * user-approved desugaring (no {@code $SwitchMap}): the selector is stashed in a synthetic local and
     * each case label compared against it (an enum by reference {@code IF_ACMPEQ}, a String by
     * {@code String.equals}/{@code IFNE}); an unmatched selector falls to the default
     * ({@link #emitReferenceDispatch}).</li>
     * </ul>
     * The case bodies, fall-through, multi-label cases, {@code default} and exit-reachability are shared by both
     * strategies ({@link #emitSwitchBodies}). Each case body is a block of its own (locals it declares are
     * released before the next case); a local declared in one case and read in another via fall-through is
     * not supported. A {@code long}/{@code float}/{@code double} (or array)
     * selector is invalid for a {@code switch} and fails fast.
     */
    private void emitSwitch(
            @NotNull CodeBuilder cob,
            @NotNull SwitchStatement switchStatement,
            @NotNull LoweringContext context) {
        context.requireFrameAllowed();
        expressionEmitter.emit(cob, switchStatement.getSelector(), context);
        String selectorDescriptor = ExpressionTypes.descriptorOf(switchStatement.getSelector());

        List<SwitchCase> cases = new ArrayList<>();
        for (SwitchCase switchCase : switchStatement.getCases()) {
            cases.add(switchCase);
        }
        // One label per case (in emission order); locate the default (a no-default switch routes an
        // unmatched
        // selector straight to the exit).
        Label endLabel = cob.newLabel();
        Label[] caseLabels = new Label[cases.size()];
        for (int i = 0; i < caseLabels.length; i++) {
            caseLabels[i] = cob.newLabel();
        }
        Label defaultLabel = endLabel;
        for (int i = 0; i < cases.size(); i++) {
            if (cases.get(i).isDefault()) {
                defaultLabel = caseLabels[i];
            }
        }
        boolean noDefault = defaultLabel == endLabel;

        switch (selectorDescriptor.charAt(0)) {
            case 'I':
            case 'B':
            case 'C':
            case 'S':
                {
                    // The int-category selector is already on the stack; the switch instruction
                    // consumes it.
                    TreeMap<Integer, Label> keyToLabel = new TreeMap<>();
                    for (int i = 0; i < cases.size(); i++) {
                        for (KekropExpression label : cases.get(i).getLabels()) {
                            keyToLabel.put(intCaseKey(label), caseLabels[i]);
                        }
                    }
                    emitSwitchInsn(cob, keyToLabel, defaultLabel);
                    emitSwitchBodies(cob, cases, caseLabels, endLabel, noDefault, context);
                    return;
                }
            case 'L':
                {
                    // A reference selector (String/enum) desugars to a comparison chain. The
                    // selector is
                    // stashed in a synthetic local — so it is tested once per case without
                    // re-evaluation (side
                    // effects run once) — which stays in scope across the dispatch and the case
                    // bodies and is
                    // released when the switch block ends.
                    Label chainDefault = defaultLabel;
                    cob.block(switchScope -> {
                        int selectorSlot = switchScope.allocateLocal(TypeKind.REFERENCE);
                        switchScope.astore(selectorSlot);
                        emitReferenceDispatch(
                                switchScope,
                                cases,
                                caseLabels,
                                chainDefault,
                                selectorDescriptor,
                                selectorSlot,
                                context);
                        emitSwitchBodies(
                                switchScope, cases, caseLabels, endLabel, noDefault, context);
                    });
                    return;
                }
            default:
                throw new UnsupportedOperationException(
                        "a switch selector must be an int-category type, a String or an enum, got '"
                                + selectorDescriptor
                                + "'");
        }
    }

    /**
     * Emits the {@code switch} case bodies in declaration order (shared by the int and reference dispatch
     * strategies): each case label is bound (the dispatch left nothing on the stack), then its statements in a
     * block of their own; a {@code break} jumps to {@code endLabel} and sequential layout gives C-style
     * fall-through. The exit label is emitted only if reachable (no
     * default, some case breaks, or the last case falls through) — otherwise a dead, unreachable tail, possibly
     * at end-of-code, would be invalid.
     */
    private void emitSwitchBodies(
            @NotNull CodeBuilder cob,
            @NotNull List<SwitchCase> cases,
            Label @NotNull [] caseLabels,
            @NotNull Label endLabel,
            boolean noDefault,
            @NotNull LoweringContext context) {
        LoweringContext.BreakableContext switchContext = context.pushSwitch(endLabel);
        for (int i = 0; i < cases.size(); i++) {
            context.bindBranchTarget(cob, caseLabels[i]);
            SwitchCase switchCase = cases.get(i);
            cob.block(caseScope -> {
                for (KekropStatement statement : switchCase.getStatements()) {
                    emit(caseScope, statement, context);
                }
            });
        }
        context.popBreakable();

        boolean exitReachable =
                noDefault
                        || switchContext.isBreakUsed()
                        || Flow.fallsThrough(cases.getLast().getStatements());
        if (exitReachable) {
            context.bindBranchTarget(cob, endLabel);
        }
    }

    /**
     * Emits the reference-selector dispatch chain for a {@code String}/enum {@code switch}: for each
     * non-default case label, reload the stashed selector and compare it — an enum by reference identity
     * ({@code getstatic <enum>.<const>}; {@code IF_ACMPEQ}, valid because enum constants are singletons), a
     * String by value ({@code String.equals}; {@code IFNE}) — jumping to the case label on a match; an unmatched
     * selector falls through to a {@code goto} to {@code defaultLabel} (the switch exit when there is no
     * default). The null-selector behaviour is the accepted deviation of BYTECODE-FLOW-7.
     */
    private void emitReferenceDispatch(
            @NotNull CodeBuilder cob,
            @NotNull List<SwitchCase> cases,
            Label @NotNull [] caseLabels,
            @NotNull Label defaultLabel,
            @NotNull String selectorDescriptor,
            int selectorSlot,
            @NotNull LoweringContext context) {
        boolean stringSwitch = selectorDescriptor.equals(STRING_DESCRIPTOR);
        for (int i = 0; i < cases.size(); i++) {
            SwitchCase switchCase = cases.get(i);
            if (switchCase.isDefault()) {
                // The default is the chain's fall-through target, not a compared label.
                continue;
            }
            for (KekropExpression label : switchCase.getLabels()) {
                cob.aload(selectorSlot);
                if (stringSwitch) {
                    emitStringCaseTest(cob, label, caseLabels[i], context);
                } else {
                    emitEnumCaseTest(cob, label, caseLabels[i], context);
                }
            }
        }
        cob.goto_(defaultLabel);
    }

    /**
     * Emits one enum case test: with the selector already reloaded, push the enum constant
     * ({@code getstatic <enum>.<const>}) and {@code IF_ACMPEQ} to {@code caseLabel} — reference identity is the
     * correct match because enum constants are singletons. A non-enum label fails fast.
     */
    private void emitEnumCaseTest(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression label,
            @NotNull Label caseLabel,
            @NotNull LoweringContext context) {
        if (!(label instanceof EnumLiteralExpression)) {
            throw new UnsupportedOperationException(
                    "an enum switch case label must be an enum constant, got "
                            + label.getClass().getName());
        }
        expressionEmitter.emit(cob, label, context);
        cob.if_acmpeq(caseLabel);
    }

    /**
     * Emits one String case test: with the selector (the {@code equals} receiver) already reloaded,
     * push the String constant argument, {@code invokevirtual String.equals(Object)Z}, then {@code IFNE} to
     * {@code caseLabel}. A non-String label fails fast.
     */
    private void emitStringCaseTest(
            @NotNull CodeBuilder cob,
            @NotNull KekropExpression label,
            @NotNull Label caseLabel,
            @NotNull LoweringContext context) {
        if (!(label instanceof StringLiteralExpression)) {
            throw new UnsupportedOperationException(
                    "a String switch case label must be a String constant, got "
                            + label.getClass().getName());
        }
        expressionEmitter.emit(cob, label, context);
        cob.invokevirtual(ConstantDescs.CD_String, "equals", STRING_EQUALS);
        cob.ifne(caseLabel);
    }

    /**
     * Emits the dispatch instruction for an int {@code switch}: {@code tableswitch} when the key range is dense
     * enough, {@code lookupswitch} otherwise (a javac-style space-cost heuristic). With no case constants the
     * selector is discarded and control goes straight to the default. The {@link TreeMap} keeps the keys
     * sorted, as both instructions require.
     */
    private void emitSwitchInsn(
            @NotNull CodeBuilder cob,
            @NotNull TreeMap<Integer, Label> keyToLabel,
            @NotNull Label defaultLabel) {
        if (keyToLabel.isEmpty()) {
            cob.pop();
            cob.goto_(defaultLabel);
            return;
        }
        int count = keyToLabel.size();
        int lo = keyToLabel.firstKey();
        int hi = keyToLabel.lastKey();
        List<java.lang.classfile.instruction.SwitchCase> targets = new ArrayList<>();
        for (Map.Entry<Integer, Label> entry : keyToLabel.entrySet()) {
            targets.add(
                    java.lang.classfile.instruction.SwitchCase.of(
                            entry.getKey(), entry.getValue()));
        }
        // tableswitch stores one slot per value in [lo, hi]; lookupswitch stores a key+label pair
        // per case.
        // Compare their sizes in longs so a wide-but-sparse range cannot overflow into a giant
        // table.
        long tableCost = 4 + ((long) hi - lo + 1);
        long lookupCost = 3 + 2L * count;
        if (tableCost <= lookupCost) {
            // A value inside [lo, hi] that is not a case key falls to the default target.
            cob.tableswitch(lo, hi, defaultLabel, targets);
        } else {
            cob.lookupswitch(defaultLabel, targets);
        }
    }

    /**
     * The {@code int} key of an int-category switch case label: an {@link IntLiteralExpression} value or a
     * {@link CharLiteralExpression} value (a {@code char} switch is int-category). A String/enum label is
     * handled by the reference dispatch ({@link #emitReferenceDispatch}), not here.
     */
    private static int intCaseKey(@NotNull KekropExpression label) {
        if (label instanceof IntLiteralExpression intLiteral) {
            return intLiteral.getValue();
        }
        if (label instanceof CharLiteralExpression charLiteral) {
            return charLiteral.getValue();
        }
        throw new UnsupportedOperationException(
                "an int switch case label must be an int or char constant, got "
                        + label.getClass().getName());
    }

    /**
     * Lowers a {@code try} statement: a try-with-resources (non-empty {@code resources}) is
     * desugared by {@link #emitTryWithResources}; otherwise it routes to {@link #emitTryFinally} when a
     * {@code finally} is present, or to the catch-only {@link #emitTryCatch}.
     * <p>
     * Nested {@code try}s compose: each registers its own exception-table entries after the bodies it protects,
     * so an inner handler is always written before an enclosing one (BYTECODE-FINALLY-3).
     */
    private void emitTry(
            @NotNull CodeBuilder cob,
            @NotNull TryStatement tryStatement,
            @NotNull LoweringContext context) {
        if (!tryStatement.getResources().isEmpty()) {
            emitTryWithResources(cob, tryStatement, context);
            return;
        }
        if (tryStatement.getFinallyBlock() != null) {
            emitTryFinally(cob, tryStatement, context);
        } else {
            emitTryCatch(cob, tryStatement, context);
        }
    }

    /**
     * Lowers a try-with-resources by the JLS §14.20.3 desugaring, reusing the existing
     * finally-duplication machinery rather than a parallel emit path (the recommended strategy):
     * <ul>
     * <li><strong>Explicit {@code catch}/{@code finally} peel off.</strong> A try-with-resources that also
     * carries {@code catch} clauses or a {@code finally} is, per JLS §14.20.3, a <em>basic</em> (resources-
     * only) try-with-resources nested inside a plain {@code try}/{@code catch}/{@code finally}. So the explicit
     * handlers are lifted onto a synthetic outer {@code try} whose body is the resources-only inner
     * one, and the outer is lowered by the ordinary {@link #emitTryFinally}/{@link #emitTryCatch} — which
     * makes the resource close run <em>before</em> the explicit {@code catch} handles the exception and
     * <em>before</em> the explicit {@code finally}, for free.</li>
     * <li><strong>Resources nest, innermost first.</strong> {@code try (a; b) …} is {@code try (a) { try (b)
     * … }}, so the first resource is peeled and the rest wrapped as its body; closing therefore proceeds in
     * reverse declaration order (JLS §14.20.3). A single resource is lowered directly by
     * {@link #emitSingleResource}.</li>
     * </ul>
     */
    private void emitTryWithResources(
            @NotNull CodeBuilder cob,
            @NotNull TryStatement tryStatement,
            @NotNull LoweringContext context) {
        boolean hasCatch = !tryStatement.getCatchClauses().isEmpty();
        boolean hasFinally = tryStatement.getFinallyBlock() != null;
        if (hasCatch || hasFinally) {
            // Lift the explicit handlers onto a plain outer try wrapping the resources-only inner
            // one (JLS
            // §14.20.3). The wrapper is a normal try/catch/finally, so the established machinery
            // composes the
            // resource close with the explicit catch/finally on both the normal and the exceptional
            // path.
            TryStatement inner = resourcesOnly(tryStatement);
            TryStatementBuilder outer = new TryStatementBuilder().withTryBlock(inner);
            for (CatchClause clause : tryStatement.getCatchClauses()) {
                outer.withCatchClause(
                        clause.getTypes(), clause.getParameterName(), clause.getBody());
            }
            if (hasFinally) {
                outer.withFinallyBlock(tryStatement.getFinallyBlock());
            }
            TryStatement wrapped = outer.build();
            if (wrapped.getFinallyBlock() != null) {
                emitTryFinally(cob, wrapped, context);
            } else {
                emitTryCatch(cob, wrapped, context);
            }
            return;
        }

        // Resources-only: peel the first resource; nest the rest as its body so the innermost
        // closes first.
        List<KekropStatement> resources = new ArrayList<>();
        for (KekropStatement resource : tryStatement.getResources()) {
            resources.add(resource);
        }
        KekropStatement firstResource = resources.getFirst();
        KekropStatement body;
        if (resources.size() == 1) {
            body = tryStatement.getTryBlock();
        } else {
            TryStatementBuilder rest = new TryStatementBuilder();
            for (int i = 1; i < resources.size(); i++) {
                rest.withResource(resources.get(i));
            }
            body = rest.withTryBlock(tryStatement.getTryBlock()).build();
        }
        emitSingleResource(cob, firstResource, body, context);
    }

    /**
     * Builds the <em>basic</em> (resources-only) try-with-resources equivalent of {@code source}: the same
     * resource list and {@code try} block, with the explicit {@code catch} clauses and {@code finally} dropped
     * (they are re-attached to a synthetic outer {@code try} by {@link #emitTryWithResources}).
     */
    @NotNull
    private static TryStatement resourcesOnly(@NotNull TryStatement source) {
        TryStatementBuilder builder = new TryStatementBuilder();
        for (KekropStatement resource : source.getResources()) {
            builder.withResource(resource);
        }
        return builder.withTryBlock(source.getTryBlock()).build();
    }

    /**
     * Lowers one resource of a basic try-with-resources, structured like {@link #emitTryFinally} but
     * with the resource close as its synthetic {@code finally} (JLS §14.20.3):
     * <pre>
     * &lt;Type&gt; r = &lt;init&gt;;
     * tryStart: &lt;body&gt; (abrupt exits inline the plain close, recording a gap)
     * tryEnd: if (r != null) r.close(); goto end (only if the body falls through)
     * closeHandler: astore primary; if (r != null) { try r.close(); catch(Throwable s) primary.addSuppressed(s); }
     * aload primary; athrow
     * end:
     * </pre>
     * The <strong>normal-completion</strong> close and every <strong>abrupt-exit</strong> close are the plain
     * {@code if (r != null) r.close();} — carried by a {@link ResourceCloseStatement} pushed as a
     * {@link LoweringContext.FinallyScope}, so a {@code return}/{@code break}/{@code continue} in the body
     * inlines it exactly as a user {@code finally} would ({@link #emitAbruptExitThroughFinally}), and it composes
     * with an enclosing user {@code finally} through the same multi-cross machinery. Only the
     * <strong>exceptional</strong> path differs: it stashes the primary exception and, closing, routes any close
     * exception through {@code primary.addSuppressed(...)} ({@link #emitSuppressingResourceClose}) before
     * rethrowing the primary — the one place the two forms diverge, which is why the close is not a single uniform
     * {@code finally} handed to {@link #emitTryFinally}.
     * <p>
     * Three <strong>resource forms</strong> are accepted; they differ only in how the resource's local
     * slot is bound, after which the desugaring above is identical:
     * <ul>
     * <li>a {@code VariableDefinitionStatement} — {@code try (Type r = init) {…}}: the definition is emitted
     * in the construct's outer scope and its slot taken;</li>
     * <li>a {@link LocalVariableReferenceExpression} — the JLS 9+ existing-variable form {@code try (r) {…}}
     * over a local declared earlier in the method: nothing is declared or emitted, the existing slot is
     * bound;</li>
     * <li>a {@link MethodParameterReferenceExpression} — {@code try (p) {…}} over a method parameter, whose
     * slot was seeded positionally before lowering.</li>
     * </ul>
     * Any other form — notably a field-access resource ({@code try (this.res) {…}}, legal per JLS 9) — is
     * rejected fail-fast by {@link #requireSupportedResourceForm(KekropStatement)}, which runs before any
     * scope is opened.
     * <p>
     * <strong>Caller-side contract of the reference forms (load-bearing, BYTECODE-FINALLY-8).</strong> A reference
     * resource binds the variable's <em>slot</em>, not a snapshot of its value; the model cannot express, and
     * this emitter does not check, that the variable is {@code final} or effectively final (JLS §14.20.3.1).
     * Handlers building a reference-form resource MUST keep the referenced variable effectively final.
     * <p>
     * {@code close()} is invoked on {@code java.lang.AutoCloseable} ({@code invokeinterface}): every resource is
     * an {@code AutoCloseable}, so this is valid whatever the resource's declared type and it avoids classloading
     * that type to decide {@code invokevirtual} vs {@code invokeinterface} — the execution oracle (BYTECODE-OPACITY-8)
     * permits the simplest valid lowering, as for the switch chain.
     */
    private void emitSingleResource(
            @NotNull CodeBuilder cob,
            @NotNull KekropStatement resourceStatement,
            @NotNull KekropStatement body,
            @NotNull LoweringContext context) {
        // Reject an unsupported resource form *before* any scope is opened, so the emitter never
        // leaves an
        // open scope on the fail-fast path.
        requireSupportedResourceForm(resourceStatement);
        context.requireFrameAllowed();

        // The resource variable is live across the whole construct (body + every close copy), so a
        // *defined*
        // resource is declared in an outer scope released only after the last copy. The
        // existing-variable forms
        // declare nothing: they bind the slot the resource already occupies.
        cob.block(resourceScope -> {
            int resourceSlot;
            if (resourceStatement instanceof VariableDefinitionStatement resourceDefinition) {
                emit(resourceScope, resourceDefinition, context);
                resourceSlot = context.slotOf(resourceDefinition.getLocalVariable());
            } else if (resourceStatement
                    instanceof LocalVariableReferenceExpression localReference) {
                // JLS 9+ `try (r) {…}` over a local declared earlier in the method; slotOf fails
                // fast if undeclared.
                resourceSlot = context.slotOf(localReference.getLocalVariable());
            } else {
                // The guard above admits exactly three forms, so the only one left is the JLS 9+
                // `try (p) {…}`
                // over a method parameter; its slot is seeded positionally before lowering.
                MethodParameterReferenceExpression parameterReference =
                        (MethodParameterReferenceExpression) resourceStatement;
                resourceSlot = context.slotOf(parameterReference.getMethodParameter());
            }
            emitResourceProtectedBody(resourceScope, resourceSlot, body, context);
        });
    }

    /**
     * Emits the protected body of one resource, its normal-path close and the exceptional-path close handler (see
     * {@link #emitSingleResource}), inside the scope {@code cob} that holds the resource variable.
     */
    private void emitResourceProtectedBody(
            @NotNull CodeBuilder cob,
            int resourceSlot,
            @NotNull KekropStatement body,
            @NotNull LoweringContext context) {
        Label tryStart = cob.newLabel();
        Label tryEnd = cob.newLabel();
        Label closeHandler = cob.newLabel();
        Label end = cob.newLabel();

        // The plain close is a finally: inlined on the normal path here and, via the
        // finally-duplication
        // machinery, at any abrupt exit crossing it.
        LoweringContext.FinallyScope scope =
                new LoweringContext.FinallyScope(new ResourceCloseStatement(resourceSlot));

        context.bind(cob, tryStart);
        cob.block(tryScope -> {
            context.pushFinally(scope);
            emit(tryScope, body, context);
            context.popFinally();
        });
        int tryGapCount = scope.gaps().size();
        context.bind(cob, tryEnd);

        boolean endReachable = false;
        if (Flow.fallsThrough(body)) {
            emitPlainResourceClose(cob, resourceSlot, context);
            cob.goto_(end);
            endReachable = true;
        }

        // catch-any (the exceptional path): stash the primary exception, close the resource routing
        // any close
        // exception through primary.addSuppressed (JLS §14.20.3), then rethrow the primary.
        context.bindBranchTarget(cob, closeHandler);
        cob.block(handlerScope -> {
            int primarySlot = handlerScope.allocateLocal(TypeKind.REFERENCE);
            handlerScope.astore(primarySlot);
            emitSuppressingResourceClose(handlerScope, resourceSlot, primarySlot, context);
            handlerScope.aload(primarySlot);
            handlerScope.athrow();
        });

        // The catch-any protects the body [tryStart, tryEnd], split around any gap an abrupt-exit
        // close carved.
        registerGapped(
                cob,
                tryStart,
                tryEnd,
                scope.gaps().subList(0, tryGapCount),
                closeHandler,
                null,
                context);

        if (endReachable) {
            context.bindBranchTarget(cob, end);
        }
    }

    /**
     * Rejects any try-with-resources resource form other than the three accepted by
     * {@link #emitSingleResource}. It is a separate fail-fast guard, run before the construct's
     * scope is opened, so the rejecting path never opens a scope it does not close.
     *
     * @throws UnsupportedOperationException if the resource is neither a variable definition nor a
     *                                       local-variable / method-parameter reference — notably a
     *                                       field-access resource ({@code try (this.res) {…}}, legal per
     *                                       JLS 9), which is rejected rather than lowered into
     *                                       silently-wrong bytecode
     */
    private static void requireSupportedResourceForm(@NotNull KekropStatement resourceStatement) {
        if (resourceStatement instanceof VariableDefinitionStatement
                || resourceStatement instanceof LocalVariableReferenceExpression
                || resourceStatement instanceof MethodParameterReferenceExpression) {
            return;
        }
        throw new UnsupportedOperationException(
                "a try-with-resources resource must be a variable definition, a local-variable"
                        + " reference or a method-parameter reference, got "
                        + resourceStatement.getClass().getName());
    }

    /**
     * Emits the plain resource close {@code if (r != null) r.close();} — the normal-completion and
     * abrupt-exit form, where no primary exception is in flight. The {@code != null} guard is JLS §14.20.3;
     * {@code close()} is {@code invokeinterface} on {@code java.lang.AutoCloseable} (see
     * {@link #emitSingleResource}). The skip target is a branch target as any other.
     */
    private void emitPlainResourceClose(
            @NotNull CodeBuilder cob, int slot, @NotNull LoweringContext context) {
        Label skip = cob.newLabel();
        cob.aload(slot);
        cob.ifnull(skip);
        cob.aload(slot);
        cob.invokeinterface(AUTO_CLOSEABLE, "close", CLOSE);
        context.bindBranchTarget(cob, skip);
    }

    /**
     * Emits the exceptional-path resource close {@code if (r != null) { try { r.close(); } catch (Throwable s) {
     * primary.addSuppressed(s); } }} (JLS §14.20.3): with a primary exception already stashed in
     * {@code primarySlot}, a close that throws does not replace the primary — it is added to its suppressed list
     * and the primary still propagates. A dedicated {@code Throwable} handler over just the {@code close()} call
     * catches the close exception; it is registered here, before the handler of the enclosing construct, so its tiny
     * span is written before any enclosing handler (BYTECODE-FINALLY-3).
     */
    private void emitSuppressingResourceClose(
            @NotNull CodeBuilder cob,
            int resourceSlot,
            int primarySlot,
            @NotNull LoweringContext context) {
        Label skip = cob.newLabel();
        Label closeStart = cob.newLabel();
        Label closeEnd = cob.newLabel();
        Label suppress = cob.newLabel();
        cob.aload(resourceSlot);
        cob.ifnull(skip);
        context.bind(cob, closeStart);
        cob.aload(resourceSlot);
        cob.invokeinterface(AUTO_CLOSEABLE, "close", CLOSE);
        context.bind(cob, closeEnd);
        cob.goto_(skip);

        context.bindBranchTarget(cob, suppress);
        cob.block(suppressScope -> {
            int suppressedSlot = suppressScope.allocateLocal(TypeKind.REFERENCE);
            suppressScope.astore(suppressedSlot);
            suppressScope.aload(primarySlot);
            suppressScope.aload(suppressedSlot);
            suppressScope.invokevirtual(THROWABLE, "addSuppressed", ADD_SUPPRESSED);
        });
        context.registerHandler(cob, closeStart, closeEnd, suppress, THROWABLE);

        context.bindBranchTarget(cob, skip);
    }

    /**
     * Lowers a {@code try}/{@code catch} statement with no {@code finally} (BYTECODE-FLOW-9): one
     * exception-table entry per caught type onto the handler, normal completion jumps past the handlers,
     * and each handler stores the thrown exception into a fresh slot for the catch parameter
     * before the catch body runs.
     * <p>
     * The try block is its own scope: a local it declares is out of scope in the handlers (an exception may
     * be thrown before the local is assigned); each catch parameter and any catch-body local is likewise scoped to its handler. The exit
     * label is emitted only if reachable (the try block or some catch body falls through).
     */
    private void emitTryCatch(
            @NotNull CodeBuilder cob,
            @NotNull TryStatement tryStatement,
            @NotNull LoweringContext context) {
        List<CatchClause> clauses = new ArrayList<>();
        for (CatchClause clause : tryStatement.getCatchClauses()) {
            clauses.add(clause);
        }
        if (clauses.isEmpty()) {
            throw new UnsupportedOperationException(
                    "a try statement needs at least one catch clause");
        }
        context.requireFrameAllowed();

        Label tryStart = cob.newLabel();
        Label tryEnd = cob.newLabel();
        Label endLabel = cob.newLabel();
        Label[] handlers = new Label[clauses.size()];
        for (int i = 0; i < handlers.length; i++) {
            handlers[i] = cob.newLabel();
        }

        context.bind(cob, tryStart);
        cob.block(tryScope -> emit(tryScope, tryStatement.getTryBlock(), context));
        context.bind(cob, tryEnd);
        boolean exitReachable = Flow.fallsThrough(tryStatement.getTryBlock());
        if (exitReachable) {
            cob.goto_(endLabel);
        }

        for (int i = 0; i < clauses.size(); i++) {
            CatchClause clause = clauses.get(i);
            // The handler is entered with the exception on the stack.
            context.bindBranchTarget(cob, handlers[i]);
            cob.block(catchScope -> {
                int slot = context.declareReference(catchScope, clause.getParameterName());
                catchScope.astore(slot);
                emit(catchScope, clause.getBody(), context);
            });
            if (Flow.fallsThrough(clause.getBody())) {
                cob.goto_(endLabel);
                exitReachable = true;
            }
        }

        // The ranges are registered after the bodies, so a try nested in a body registers first and
        // the table
        // lists an inner handler before its enclosers. A multi-catch clause adds one entry per
        // caught type, all
        // targeting the one handler.
        for (int i = 0; i < clauses.size(); i++) {
            for (KekropType type : clauses.get(i).getTypes()) {
                context.registerHandler(cob, tryStart, tryEnd, handlers[i], exceptionType(type));
            }
        }

        if (exitReachable) {
            context.bindBranchTarget(cob, endLabel);
        }
    }

    /**
     * Lowers a {@code try}/[{@code catch}]/{@code finally} statement by <strong>finally
     * duplication</strong> (javac-style; JSR/RET is obsolete): the {@code finally} block is inlined on every
     * normal-completion path, at every abrupt exit ({@code return}/{@code break}/{@code continue}) that crosses
     * it, and once more in a synthetic catch-any handler that rethrows.
     * <pre>
     * tryStart: &lt;try body&gt; (abrupt exits inline the finally in-line, recording a gap)
     * tryEnd: &lt;finally&gt; goto end (only if the try body falls through)
     * handler_i: astore p_i; bodyStart_i: &lt;catch body&gt; bodyEnd_i: &lt;finally&gt; goto end
     * catchAny: astore exc; &lt;finally&gt; aload exc; athrow
     * end:
     * </pre>
     * The exception table protects the try body with the specific catches then the catch-any, and protects
     * each catch body with the catch-any — so an exception anywhere runs the {@code finally} and propagates.
     * Every inlined normal-path {@code finally} copy sits <em>outside</em> the protected ranges (between
     * {@code tryEnd}/{@code bodyEnd_i} and the next handler); every inlined <em>abrupt-exit</em> copy sits
     * <em>inside</em> the body but is carved out by a {@link LoweringContext.FinallyScope} gap, so neither is
     * re-entered. The gaps are recorded as the try/catch bodies are emitted (inside a pushed {@code FinallyScope})
     * and the protected ranges are split around them afterwards ({@link #registerGapped}), once every gap is known.
     * <p>
     * <strong>A non-normally-completing {@code finally} (JLS §14.21).</strong> The {@code goto end} in the
     * diagram's normal-path copies and the {@code aload exc; athrow} rethrow tail in the catch-any copy are each
     * reachable only if the {@code finally} copy immediately before them can itself complete normally
     * ({@link Flow#fallsThrough}). A {@code finally} ending in its own {@code return}/{@code throw}/{@code break}/
     * {@code continue} overrides the try/catch outcome entirely (per JLS §14.21 the whole {@code try} statement
     * then never completes normally either, see {@link Flow#fallsThrough(KekropStatement)}) — so the tail after
     * it would be unreachable code. This lowering therefore omits that tail rather than emit it unconditionally.
     */
    private void emitTryFinally(
            @NotNull CodeBuilder cob,
            @NotNull TryStatement tryStatement,
            @NotNull LoweringContext context) {
        // getFinallyBlock() is @Nullable on the model, but this lowering is only routed to when the
        // block is
        // present (both callers test it first) — state that invariant rather than assume it.
        KekropStatement finallyBlock =
                Objects.requireNonNull(
                        tryStatement.getFinallyBlock(),
                        "emitTryFinally is only entered when the try statement carries a finally block");
        FinallyBody finallyBody = new ModelFinally(finallyBlock);
        // JLS §14.21: if the finally block itself cannot complete normally (it ends in a
        // return/throw/break/
        // continue), every inlined copy of it is terminal — the GOTO to `end` after the normal-path
        // copies and
        // the `aload exc; athrow` rethrow tail after the catch-any copy would be unreachable code.
        // Computed once: it governs all three copies below.
        boolean finallyFallsThrough = Flow.fallsThrough(finallyBlock);
        List<CatchClause> clauses = new ArrayList<>();
        for (CatchClause clause : tryStatement.getCatchClauses()) {
            clauses.add(clause);
        }
        context.requireFrameAllowed();

        Label tryStart = cob.newLabel();
        Label tryEnd = cob.newLabel();
        Label catchAny = cob.newLabel();
        Label end = cob.newLabel();
        Label[] handlers = new Label[clauses.size()];
        Label[] catchBodyStarts = new Label[clauses.size()];
        Label[] catchBodyEnds = new Label[clauses.size()];
        for (int i = 0; i < clauses.size(); i++) {
            handlers[i] = cob.newLabel();
            catchBodyStarts[i] = cob.newLabel();
            catchBodyEnds[i] = cob.newLabel();
        }

        // One finally scope for the whole try: pushed only while a protected body is being emitted
        // so an abrupt
        // exit inside it records a gap on this scope; the gaps live on the scope across all bodies
        // for the
        // post-hoc range split.
        LoweringContext.FinallyScope scope = new LoweringContext.FinallyScope(finallyBody);
        boolean endReachable = false;

        // try body (finally-protected) → normal-path finally copy (outside the protected range) →
        // end.
        context.bind(cob, tryStart);
        cob.block(tryScope -> {
            context.pushFinally(scope);
            emit(tryScope, tryStatement.getTryBlock(), context);
            context.popFinally();
        });
        int tryGapCount = scope.gaps().size();
        context.bind(cob, tryEnd);
        if (Flow.fallsThrough(tryStatement.getTryBlock())) {
            emitFinallyCopy(cob, finallyBody, context);
            // The finally copy runs either way; the GOTO past it is reachable only if the copy
            // itself can fall
            // through (otherwise it ends in a return/throw/break/continue and the GOTO would be
            // dead code).
            if (finallyFallsThrough) {
                cob.goto_(end);
                endReachable = true;
            }
        }

        // catch handlers: each stores the exception, runs its body (finally-protected), then the
        // normal-path
        // finally copy (outside the catch-any range, which ends at bodyEnd_i) → end.
        int[] catchGapStart = new int[clauses.size()];
        int[] catchGapEnd = new int[clauses.size()];
        for (int i = 0; i < clauses.size(); i++) {
            CatchClause clause = clauses.get(i);
            int clauseIndex = i;
            context.bindBranchTarget(cob, handlers[i]);
            cob.block(catchScope -> {
                int slot = context.declareReference(catchScope, clause.getParameterName());
                catchScope.astore(slot);
                context.bind(catchScope, catchBodyStarts[clauseIndex]);
                catchGapStart[clauseIndex] = scope.gaps().size();
                context.pushFinally(scope);
                emit(catchScope, clause.getBody(), context);
                context.popFinally();
                catchGapEnd[clauseIndex] = scope.gaps().size();
                context.bind(catchScope, catchBodyEnds[clauseIndex]);
            });
            if (Flow.fallsThrough(clause.getBody())) {
                emitFinallyCopy(cob, finallyBody, context);
                // Same reachability guard as the try-body normal path above.
                if (finallyFallsThrough) {
                    cob.goto_(end);
                    endReachable = true;
                }
            }
        }

        // catch-any (finally for the exceptional path): store the exception, run the finally,
        // rethrow it — but
        // only if the finally copy can itself fall through to the rethrow; otherwise the finally's
        // own terminal
        // (return/throw/break/continue) already decides the outcome and the rethrow tail would be
        // unreachable.
        context.bindBranchTarget(cob, catchAny);
        cob.block(rethrowScope -> {
            int excSlot = rethrowScope.allocateLocal(TypeKind.REFERENCE);
            rethrowScope.astore(excSlot);
            emitFinallyCopy(rethrowScope, finallyBody, context);
            if (finallyFallsThrough) {
                rethrowScope.aload(excSlot);
                rethrowScope.athrow();
            }
        });

        // Register the exception table now that every gap is known. The try body's gaps (gaps[0,
        // tryGapCount))
        // carve the specific catches and the catch-any over [tryStart, tryEnd]; each catch body's
        // gaps carve the
        // catch-any over [bodyStart_i, bodyEnd_i]. Specific catches are registered before the
        // catch-any so a
        // span-equal sub-range keeps the "specific before finally" priority.
        List<LoweringContext.Gap> tryGaps = scope.gaps().subList(0, tryGapCount);
        for (int i = 0; i < clauses.size(); i++) {
            for (KekropType type : clauses.get(i).getTypes()) {
                registerGapped(
                        cob, tryStart, tryEnd, tryGaps, handlers[i], exceptionType(type), context);
            }
        }
        registerGapped(cob, tryStart, tryEnd, tryGaps, catchAny, null, context);
        for (int i = 0; i < clauses.size(); i++) {
            List<LoweringContext.Gap> bodyGaps =
                    scope.gaps().subList(catchGapStart[i], catchGapEnd[i]);
            registerGapped(
                    cob, catchBodyStarts[i], catchBodyEnds[i], bodyGaps, catchAny, null, context);
        }

        if (endReachable) {
            context.bindBranchTarget(cob, end);
        }
    }

    /**
     * Registers a handler's protected range {@code [rangeStart, rangeEnd]} split around {@code gaps}:
     * one exception entry per sub-range {@code [cursor, gap.start]}, then {@code [last gap.end,
     * rangeEnd]}. The gaps are emission-ordered and disjoint, so a left-to-right walk yields the sub-ranges
     * directly. A sub-range that turns out empty (the abrupt exit was the first or last thing in the region) is
     * not registered ({@link LoweringContext#registerHandler}).
     */
    private void registerGapped(
            @NotNull CodeBuilder cob,
            @NotNull Label rangeStart,
            @NotNull Label rangeEnd,
            @NotNull List<LoweringContext.Gap> gaps,
            @NotNull Label handler,
            @Nullable ClassDesc catchType,
            @NotNull LoweringContext context) {
        Label cursor = rangeStart;
        for (LoweringContext.Gap gap : gaps) {
            context.registerHandler(cob, cursor, gap.start(), handler, catchType);
            cursor = gap.end();
        }
        context.registerHandler(cob, cursor, rangeEnd, handler, catchType);
    }

    /**
     * Emits an inlined copy of a {@link FinallyBody} on a normal-completion or exceptional path,
     * in its own scope so any local it declares is released afterwards. The copy runs
     * with the {@code finally}-protected region inactive (it is emitted outside every protected range), so a
     * {@code return} inside the {@code finally} itself is not treated as crossing this {@code finally}. The two
     * body shapes are lowered by their own path: a {@link ModelFinally} is a model statement lowered by
     * {@link #emit}; a {@link ResourceCloseStatement} is the synthetic try-with-resources close lowered by
     * {@link #emitPlainResourceClose} (it is not a {@code KekropStatement}, so it cannot go through {@link #emit}).
     */
    private void emitFinallyCopy(
            @NotNull CodeBuilder cob,
            @NotNull FinallyBody finallyBody,
            @NotNull LoweringContext context) {
        cob.block(copyScope -> {
            switch (finallyBody) {
                case ModelFinally modelFinally ->
                        emit(copyScope, modelFinally.statement(), context);
                case ResourceCloseStatement resourceClose ->
                        emitPlainResourceClose(copyScope, resourceClose.getResourceSlot(), context);
            }
        });
    }

    /**
     * The class descriptor of a caught exception type, derived from its erased descriptor so any
     * reference {@link KekropType} works (the catch type list is typed as {@code KekropType}, not the concrete
     * {@code KekropComplexType} {@link TypeMapper} expects).
     */
    @NotNull
    private static ClassDesc exceptionType(@NotNull KekropType type) {
        return Jvm.classDesc(DescriptorErasure.erasedDescriptor(type));
    }

    /**
     * The kind of the value-return instruction for the returned expression, keyed by its value's JVM type
     * (via {@link ExpressionTypes#descriptorOf}). A {@code void} value cannot be returned and fails fast.
     */
    @NotNull
    private static TypeKind returnKindFor(@NotNull KekropExpression value) {
        TypeKind kind = Jvm.kind(ExpressionTypes.descriptorOf(value));
        if (kind == TypeKind.VOID) {
            throw new UnsupportedOperationException("Cannot return a void value");
        }
        return kind;
    }

    /** The {@link TypeKind} of a value of {@code type}, from its erased descriptor. */
    @NotNull
    private static TypeKind kindOf(@NotNull KekropType type) {
        return Jvm.kind(DescriptorErasure.erasedDescriptor(type));
    }

    /**
     * Lowers an explicit constructor invocation: {@code aload_0}, the arguments left-to-right, then
     * {@code invokespecial <target>.<init>(argDescriptors)V}. The node carries no callee model, so — exactly
     * as {@code new T(args)} does — the {@code <init>} descriptor is synthesised from the
     * <em>argument expression types</em> (the exact-match consequences for the arguments: BYTECODE-CONSTRUCTORS-3).
     * <p>
     * <strong>Frames are blocked while the arguments are lowered (BYTECODE-CONSTRUCTORS-5).</strong> An argument that
     * would need a stack-map frame (a ternary {@code ?:}, a comparison, {@code &&}/{@code ||}) is rejected
     * fail-fast. The guard sits in {@link LoweringContext}, which every branching construct consults
     * before it binds a branch target, so it cannot be outgrown by a new branching expression kind. This block
     * nests inside the wider pre-super window {@code MethodBodyEmitter} opens for a constructor body
     * — the {@code finally} below restores into that outer block rather than clearing it, and it is
     * {@code MethodBodyEmitter}, not this method, that lifts the outer block once this whole statement (not
     * just its arguments) has been lowered.
     * <p>
     * <strong>Rejected in a static enclosing member.</strong> The leading {@code aload_0} assumes slot 0
     * holds the (uninitialized) {@code this}, which is true only inside a constructor; in a {@code static} method
     * or a {@code <clinit>} that slot holds the first parameter (or nothing), and JLS §8.8.7.1 allows an explicit
     * constructor invocation only in a constructor body. The model imposes no such restriction on where a
     * {@code SuperConstructorInvocation}/{@code ThisConstructorInvocation} statement may sit, so the check is made
     * here — through {@link LoweringContext#requireInstanceContext}, the same guard the {@code this}/{@code super}
     * receiver branches of {@link ExpressionEmitter} use, so slot 0 has one gate rather than two.
     *
     * @param receiverKeyword the invocation as written ({@code this()} or {@code super()}), for that message
     */
    private void emitConstructorInvocation(
            @NotNull CodeBuilder cob,
            @NotNull ReadOnlyKekropExpressionList arguments,
            @NotNull String targetInternalName,
            @NotNull String receiverKeyword,
            @NotNull LoweringContext context) {
        context.requireInstanceContext(receiverKeyword);
        cob.aload(cob.receiverSlot());
        StringBuilder descriptor = new StringBuilder("(");
        String previousFrameBlock = context.blockFrames(FRAMES_BLOCKED_BEFORE_INIT);
        try {
            for (KekropExpression argument : arguments) {
                expressionEmitter.emitAbove(cob, argument, context);
                descriptor.append(ExpressionTypes.descriptorOf(argument));
            }
        } finally {
            // Restore rather than clear: inside a constructor body this call is reached from the
            // wider
            // pre-super window MethodBodyEmitter already opened, and that outer block must
            // survive this one (MethodBodyEmitter lifts it once the whole statement is done).
            context.restoreFrameBlock(previousFrameBlock);
        }
        descriptor.append(")V");
        cob.invokespecial(
                Jvm.ofInternalName(targetInternalName),
                ConstantDescs.INIT_NAME,
                Jvm.methodType(descriptor.toString()));
    }

    /**
     * The internal name of the superclass to target for a {@code super()} call: the plain class's declared
     * superclass, or {@code java/lang/Object} when none is set (the model carries {@code null} for the
     * implicit {@code Object} superclass, BYTECODE-HEADER-1). Only a {@link KekropPlainClass} carries constructors,
     * so any other owner kind is a contract violation and fails fast.
     */
    private static String superTargetInternalName(@NotNull KekropClass<?> owner) {
        if (!(owner instanceof KekropPlainClass plainOwner)) {
            throw new UnsupportedOperationException(
                    "a super() call is only supported on a plain class, not "
                            + owner.getClass().getName());
        }
        KekropComplexType superType = plainOwner.getSuperClassType();
        return superType != null ? TypeMapper.toInternalName(superType) : OBJECT_INTERNAL_NAME;
    }
}

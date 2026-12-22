package org.kekrop.bytecode.write;

import java.lang.classfile.CodeBuilder;
import java.lang.classfile.MethodBuilder;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocation;
import org.kekrop.model.ast.statement.thisconstructorinvocation.ThisConstructorInvocation;

/**
 * Write-side driver for a handler-<em>generated</em> method body: opens the method's {@code CodeBuilder},
 * lowers each statement of the body via {@link StatementEmitter} (which in turn uses
 * {@link ExpressionEmitter}) and closes the {@code Code} attribute. Standalone — parallel to the annotation pair
 * and the signature pair — and the top of the body back-end trio.
 * <p>
 * This is the generated-body path only; an existing (opaque) body is never routed here — it is passed through
 * from the original bytes by {@link OpaqueBodyCopier} (BYTECODE-OPACITY-5).
 * <p>
 * <strong>Sizes and frames are the builder's.</strong> The emitters track no operand-stack height and no frame
 * state: the {@code CodeBuilder} computes {@code max_stack} and {@code max_locals} and generates the
 * {@code StackMapTable}, merging reference types through the {@code ClassHierarchyResolver} of the write options,
 * and hands out the local slots (BYTECODE-LOWERING-2, BYTECODE-LOWERING-3). The body is built inside a
 * {@code CodeTransform} that counts the instructions passing through, so a protected range that covers no
 * instruction is recognised and left out of the exception table.
 * <p>
 * <strong>The pre-super window.</strong> Inside a constructor, before the
 * explicit invocation ({@code super(...)}/{@code this(...)}) completes, local slot 0 holds an
 * <em>uninitialized</em> {@code this}. A statement that needs a stack-map frame there is rejected, a permanent
 * limit of the writer (BYTECODE-CONSTRUCTORS-7). For a constructor body ({@link EnclosingMember#isConstructor()})
 * this class blocks frame-needing constructs from the very first statement — closing the pre-existing hole beside
 * the guard on the invocation's own arguments ({@code StatementEmitter#emitConstructorInvocation}) — and lifts the
 * block the moment the top-level explicit invocation statement has been lowered.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class MethodBodyEmitter {

    /**
     * Fail-fast message for a construct that needs a stack-map frame placed <strong>before</strong> the
     * explicit constructor invocation completes — see the class javadoc.
     */
    private static final String FRAMES_BLOCKED_BEFORE_EXPLICIT_INVOCATION =
            "a statement placed before the explicit constructor invocation "
                    + "(super(...)/this(...)) that needs a stack-map frame (a branching initializer, a "
                    + "comparison, a loop, a switch, a try) is not supported: a frame emitted before the "
                    + "<init> call completes would have to type `this` as uninitializedThis "
                    + "(JVMS §4.10.1.4) over a non-empty operand stack, which the lowering does not "
                    + "describe (BYTECODE-CONSTRUCTORS-5, BYTECODE-CONSTRUCTORS-7). This is a permanent limit, not "
                    + "a later sub-slice — the workaround is to hoist the branching computation into a "
                    + "static helper method (a local cannot be assigned before super()/this() either).";

    private final StatementEmitter statementEmitter = new StatementEmitter();
    private final ExternalCallResolver externalResolver;
    private final ConstructorResolver constructorResolver;

    /**
     * @param externalResolver the resolver supplying the invoke opcode for an external method invocation
     * lowered in this body (BYTECODE-CALLS-1)
     * @param constructorResolver the resolver answering whether a {@code new} expression's synthesised
     * constructor descriptor actually exists on the target type (BYTECODE-CREATION-5)
     */
    MethodBodyEmitter(
            @NotNull ExternalCallResolver externalResolver,
            @NotNull ConstructorResolver constructorResolver) {
        this.externalResolver = externalResolver;
        this.constructorResolver = constructorResolver;
    }

    /**
     * Emits the {@code Code} attribute for {@code body} on an already-opened {@code methodBuilder}: the
     * statement lowering, then the optional implicit {@code return}.
     *
     * @param methodBuilder the method builder to emit the body into
     * @param owner the class that owns the body (the target source for {@code super}/
     * {@code this} constructor invocations)
     * @param body the statement list to lower
     * @param parameters the method's parameters in declaration order, each seeded at its positional slot so a
     * {@code MethodParameterReferenceExpression} resolves
     * @param appendImplicitVoidReturn whether to append a trailing {@code RETURN} when the body can complete
     * normally without one — true for a constructor, a static initializer,
     * and a {@code void} method (a default constructor's body is just
     * {@code super()}, BYTECODE-CONSTRUCTORS-1)
     * @param enclosingMember the member this body belongs to — its human-readable description,
     * whether it is static, and whether it is a constructor. A static
     * member's local slot 0 holds the first parameter rather than
     * {@code this}, so a {@code this}/{@code super} in the body is rejected
     * fail-fast, naming that member; a constructor's body
     * opens the pre-super frame-block window until the explicit invocation
     * completes (see the class javadoc)
     */
    void emit(
            @NotNull MethodBuilder methodBuilder,
            @NotNull KekropClass<?> owner,
            @NotNull ReadOnlyKekropStatementList body,
            @NotNull List<KekropMethodParameter> parameters,
            boolean appendImplicitVoidReturn,
            @NotNull EnclosingMember enclosingMember) {
        // One lowering context per body: the owning class, the local names (the parameter names
        // mapped to their
        // positional slots so a MethodParameterReferenceExpression resolves; declared locals are
        // allocated by the
        // builder above them) and the frame guard.
        LoweringContext context =
                new LoweringContext(owner, externalResolver, constructorResolver, enclosingMember);
        methodBuilder.withCode(code ->
                code.transforming(
                        context.instructionCounter(),
                        cob ->
                                emitBody(
                                        cob,
                                        body,
                                        parameters,
                                        appendImplicitVoidReturn,
                                        enclosingMember,
                                        context)));
    }

    private void emitBody(
            @NotNull CodeBuilder cob,
            @NotNull ReadOnlyKekropStatementList body,
            @NotNull List<KekropMethodParameter> parameters,
            boolean appendImplicitVoidReturn,
            @NotNull EnclosingMember enclosingMember,
            @NotNull LoweringContext context) {
        for (int position = 0; position < parameters.size(); position++) {
            context.seedParameter(parameters.get(position), cob.parameterSlot(position));
        }

        // A constructor body opens the pre-super frame-block window from its very first
        // statement — a fresh context carries no block yet, so this is never a nested re-block. The
        // window is lifted the moment the top-level explicit constructor invocation has been
        // lowered
        // (isExplicitConstructorInvocation); StatementEmitter#emitConstructorInvocation nests its
        // own
        // block/restore cycle around the invocation's arguments inside this window and restores
        // back into it, so the two guards compose rather than fight.
        boolean preSuperWindowOpen = enclosingMember.isConstructor();
        if (preSuperWindowOpen) {
            context.blockFrames(FRAMES_BLOCKED_BEFORE_EXPLICIT_INVOCATION);
        }

        for (KekropStatement statement : body) {
            statementEmitter.emit(cob, statement, context);
            if (preSuperWindowOpen && isExplicitConstructorInvocation(statement)) {
                // `this` is now initialized: lift the block for the remainder of the body.
                context.restoreFrameBlock(null);
                preSuperWindowOpen = false;
            }
        }

        // A void member whose body can fall off the end needs a terminal RETURN to be valid
        // bytecode (e.g. a
        // default constructor's body is only super()). When the body cannot complete normally (it
        // ends in a
        // return/throw on every path), the implicit RETURN would be unreachable dead code, so skip
        // it.
        if (appendImplicitVoidReturn && Flow.fallsThrough(body)) {
            cob.return_();
        }
    }

    /**
     * Whether {@code statement} is the explicit constructor invocation that ends a constructor's pre-super
     * frame-block window: a top-level {@link SuperConstructorInvocation} or
     * {@link ThisConstructorInvocation}. Only the top-level placement is recognised — the ordinary shape
     * every constructor body uses (BYTECODE-CONSTRUCTORS-1); a hypothetical invocation nested deeper (e.g. inside an
     * {@code if}) is outside this slice's scope.
     */
    private static boolean isExplicitConstructorInvocation(@NotNull KekropStatement statement) {
        return statement instanceof SuperConstructorInvocation
                || statement instanceof ThisConstructorInvocation;
    }
}
